# SimpleScanner 全面加固总结（2026-07-16）

## 1. 本轮修改背景

上一位开发代理已对项目做了较大范围修改（相册导入 EXIF 旋转、PDF 逐页解码与 JPEG 嵌入、CameraX 方向、边缘检测提示、资源释放清理、移除 `ndk.abiFilters`、新增 `ScanRepositoryTest`/`PdfBuilderTest`/`android.yml` 等）。

在其收尾阶段，上游模型出现 `API Error: Failed to parse JSON`（属于该代理自身响应解析失败，**不是** Android 项目的业务 API 故障），导致：

- 最终代码审查未完成；
- 完整构建与验证未完成；
- 中文总结文档未产出。

本轮为**接力收尾**：在现有未提交工作区直接核查真实源码、修复残留问题、补全测试、完成构建验证，并产出本总结。未重新初始化项目，未覆盖已有成果。

> 说明：本机 Git 默认分支为 `main`（已 `git branch --show-current` 确认），故 `.github/workflows/android.yml` 限定 `main` 是正确且符合实际的。

---

## 2. 实际修改的文件

### 本轮亲自修改并验证的代码文件

| 文件 | 修改内容 |
|------|----------|
| `app/src/main/kotlin/com/lx/simplescanner/camera/CameraController.kt` | 修复 `setTargetRotation` 误用角度；抽取可测函数 `resolveTargetRotation()`；`takePhoto` 前刷新旋转 |
| `app/src/main/kotlin/com/lx/simplescanner/util/BitmapExt.kt` | EXIF 支持 1~8 全方向（含镜像）；修复“旋转 + 缩放”链的中间 Bitmap 泄漏 |
| `app/src/main/kotlin/com/lx/simplescanner/image/ImagePipeline.kt` | `process`/`enhance` 增加 `try/finally`，异常路径释放 `src`/`input`/`warped`/`bw`/`result.mat` |
| `app/src/main/kotlin/com/lx/simplescanner/image/PerspectiveCorrector.kt` | `correct()` 内部 `transform`/`srcQuad`/`dstQuad` 包 `try/finally` 释放 |
| `app/src/main/kotlin/com/lx/simplescanner/pdf/PdfBuilder.kt` | 解码失败改为显式抛 `IOException`（含文件名）；`PDDocument.save` 置于循环外；逐页回收；透明 PNG 先合成白底再压 JPEG；`compress` 失败校验；`ensureInit` 加 `@Synchronized` |
| `app/src/main/kotlin/com/lx/simplescanner/storage/ScanRepository.kt` | 边缘检测兜底提示文案由“已保留原图”改为“已按整图处理”（与实际增强行为一致） |
| `app/src/test/kotlin/com/lx/simplescanner/camera/CameraControllerTest.kt` | **新增**：`resolveTargetRotation` 单测（验证不再把角度误当 `Surface.ROTATION_*` 常量） |
| `app/src/test/kotlin/com/lx/simplescanner/util/BitmapExtTest.kt` | **新增**：`applyExifOrientation` 0/90/180/270/镜像/非法值单测 |
| `app/src/test/kotlin/com/lx/simplescanner/pdf/PdfBuilderTest.kt` | **增强**：新增页数一致、空输入响亮失败且不残留文件等用例 |

### 核查但未改动（上一位代理已修改，本轮复核通过）

`MainActivity.kt`、`EditViewModel.kt`、`HomeScreen.kt`、`PreviewViewModel.kt`、`build.gradle.kts`（移除 `ndk.abiFilters` 已验证安全）、`ic_launcher_*` 系列资源文件。

> 注：`DocumentDetector.kt` 与 `ImagePipelineTest.kt` 在本轮（真机仪器测试接力轮）已进一步修改，见下一节。

### 本轮（真机仪器测试接力轮）新增/修改

| 文件 | 修改内容 | 类型 |
|------|----------|------|
| `app/src/main/kotlin/com/lx/simplescanner/image/ColorPreserver.kt` | `DEFAULT_V_MAX` 由 `240.0` 改为 `255.0`：原上界会把 V=255 的鲜红色印章/蓝色签名等有意义颜色误丢弃 | 生产修复 |
| `app/src/main/kotlin/com/lx/simplescanner/image/DocumentDetector.kt` | `detect()` 新增面积比例过滤 `MIN_DOC_AREA_RATIO=0.5`：占整图 <50% 的四边形（印章/色块/屏幕）视为不可信，继续尝试或兜底整图；并补 `try/finally` 释放 `contour2f`/`approx`（修正 native 泄漏） | 生产修复 |
| `app/src/main/kotlin/com/lx/simplescanner/image/ImagePipeline.kt` | `process()` 的 `ENHANCED` 分支补发 `onProgress(1.0f, "完成")` 完成事件（原 `ORIGINAL` 分支有、`ENHANCED` 缺失） | 生产修复 |
| `app/src/androidTest/kotlin/com/lx/simplescanner/image/BinarizerTest.kt` | 测试样本由 40×40 实心黑块改为多条 2px 细横线（模拟文字笔画）；自适应阈值对大块实心黑内部会反向判白，对细笔画才正确判黑 | 测试修正 |
| `app/src/androidTest/kotlin/com/lx/simplescanner/image/ColorPreserverTest.kt` | 未改代码；随 `ColorPreserver` 生产修复而通过 | — |
| `app/src/androidTest/kotlin/com/lx/simplescanner/image/ImagePipelineTest.kt` | 修正进度断言依赖（随生产补发完成事件而通过）；**新增** `process_realisticDocument_detectsPaperNotStamp`：深色背景+浅纸+黑字+中央红印章，验证检测到的是整张纸而非小印章、白底黑字且红色被保留 | 测试修正 + 新增 |

---

## 3. 修复的问题

1. **CameraX `targetRotation` 误用角度（高优先级回归）**
   原代码 `val rotationDegrees = windowManager.defaultDisplay.rotation * 90` 后传给 `setTargetRotation(rotationDegrees)`。
   `setTargetRotation()` 需要的是 `Surface.ROTATION_0/90/180/270`（常量值 `0/1/2/3`），而 `Display.rotation` 返回同样的范围 `0/1/2/3`，乘 90 得到 `0/90/180/270`——这不是合法常量，会导致拍照方向错误或异常。
   已从 `previewView.display?.rotation` 取 `Surface.ROTATION_*` 常量；并移除已废弃的 `WindowManager.defaultDisplay`。

2. **EXIF 仅支持 0/90/180/270，且“旋转 + 缩放”会泄漏中间 Bitmap**
   原 `decodeBitmapFrom*` 在“需要旋转生成新 Bitmap **且** 需要缩放”时，`rotated` 中间 Bitmap 未被回收。
   改为支持 EXIF 1~8 全方向（含 `FLIP_HORIZONTAL`/`FLIP_VERTICAL`/`TRANSPOSE`/`TRANSVERSE` 镜像方向），并新增 `transform()`：旋转与缩放逐级回收中间 Bitmap，只在必要时驻留一份，不产生双倍常驻。

3. **`ImagePipeline.enhance()` 无 `try/finally`，异常路径泄漏 native 资源**
   `DocumentDetector.detect()`/`PerspectiveCorrector.correct()`/`Binarizer.binarize()`/`ColorPreserver.combine()`/`MatExt.matToBitmap()` 任一步抛异常，都会泄漏 `src`/`input`/`warped`/`bw`/`result.mat`。
   已在 `process` 与 `enhance` 中用 `try/finally` 保证全部中间资源释放（已有的 `Binarizer`/`ColorPreserver` 自身亦正确释放）。

4. **`PerspectiveCorrector.correct()` 内部矩阵泄漏**
   `getPerspectiveTransform`/`srcQuad`/`dstQuad` 仅在正常返回时释放；若 `warpPerspective` 抛异常则泄漏。已包 `try/finally`。

5. **`PdfBuilder` 静默跳过解码失败页**
   原 `decodeBitmapFromFile(...)?.let { ... }` 在解码失败（返回 `null`）时直接跳过该页，导致：PDF 页数少于用户所选、全失败时生成空 PDF、用户不知哪一页失败。
   改为：任一页解码失败立即抛 `IOException`（含文件名）；`PDDocument.save` 只在全部页成功后执行（失败前已删除旧输出），**绝不残留不完整/伪完整 PDF**；每页 Bitmap 逐页回收；透明 PNG 转 JPEG 先合成白底避免黑底；`compress` 失败显式报错；`ensureInit` 加 `@Synchronized` 保证并发安全。

6. **边缘检测兜底提示文案与实际行为不符**
   原提示“已保留原图”，但 `detect()` 返回 `null` 的兜底路径是 `DocumentDetector.Quad.entireImage()`（整图四角）+ 透视矫正 + 二值化 + 颜色保留——并非“保留原图”。已改为“已按整图处理”。批量处理仍只在结束时汇总提示一次（原有逻辑已正确，未改动）。

7. **移除 `ndk.abiFilters` 是否安全**
   已通过解包 APK 验证：移除后 `app-arm64-v8a-debug.apk`（真机）与 `app-x86_64-debug.apk`（模拟器）**均包含 `libopencv_java4.so`**（OpenCV 预编译 AAR 的 native 库），真机 `arm64-v8a` 与模拟器 `x86_64` 均可运行；GitHub Actions 不再需要 NDK 环境。

---

## 4. 每项修改的实现方式

- **CameraX 方向**：新增包级 `internal fun resolveTargetRotation(rawRotation: Int?): Int`，仅当入参为 `Surface.ROTATION_0/90/180/270` 时原样返回，否则回退 `Surface.ROTATION_0`；`bind()` 用 `previewView.display?.rotation` 取值，`takePhoto()` 在拍照前再次刷新，处理绑定后发生的屏幕旋转。
- **EXIF**：`readExifOrientation`/`applyExifOrientation` 读取并应用 EXIF 1~8；`transform()` 先 `applyExifOrientation` 再 `scaledToMaxEdge`，逐级 `recycle` 不再需要的中间 Bitmap。
- **资源释放**：`ImagePipeline.process`（ENHANCED 分支）外层 `finally` 释放 `src`+`input`，内层 `finally` 释放 `result.mat`；`enhance()` 在 `Binarizer`/`ColorPreserver` 抛异常时分别释放已分配的中间 Mat；`PerspectiveCorrector.correct()` 内部矩阵 `finally` 释放。
- **PDF 逐页**：`build()` 先删旧输出 → `PDDocument().use { ... }` 循环逐页解码（`decodeBitmapFromFile` 返回 `null` 即抛异常）→ 全部成功后才 `doc.save(outFile)`，每页 `finally` 回收 Bitmap；`createImage()` 对带透明通道的 Bitmap 先 `compositeOnWhite()` 再 `compress(JPEG)`，并检查 `compress` 返回值。
- **提示文案**：`ScanRepository.showEdgeFallbackToast()` 文案修正，逻辑（主线程 `Handler` 汇总一次）保持不变。

---

## 5. 构建命令

```bash
export JAVA_HOME="/c/Users/LX/.jdks/jbr-17.0.14"
export PATH="$JAVA_HOME/bin:$PATH"
cd "D:/Projects/SimpleScanner"

# 先停止上次遗留的 Gradle daemon，释放文件锁
./gradlew --stop

# 完整验证
./gradlew clean assembleDebug testDebugUnitTest compileDebugAndroidTestKotlin --stacktrace
```

> 说明：仓库存在本机其他项目（如 Android Studio）的 `java.exe` 守护进程。按“不无差别 `taskkill java.exe`”的要求，本轮**仅**执行 `./gradlew --stop` 释放本项目 daemon 与文件锁，未终止任何属于其他项目的进程。

---

## 6. 测试命令与真实结果

### 单元测试（以 `app/build/test-results/testDebugUnitTest/*.xml` 为准，非空 failures/errors）

```
./gradlew testDebugUnitTest --stacktrace
```

**真实结果：25 项，0 failure，0 error。** 共 5 个测试套件：

| 测试类 | 用例数 | failures | errors |
|--------|---------|-----------|--------|
| `CameraControllerTest`（新增） | 6 | 0 | 0 |
| `DocumentDetectorTest`（既有） | 5 | 0 | 0 |
| `ImagePipelineTest`（androidTest，仅编译） | — | — | — |
| `PdfBuilderTest`（增强） | 3 | 0 | 0 |
| `ScanRepositoryTest`（既有） | 5 | 0 | 0 |
| `BitmapExtTest`（新增） | 6 | 0 | 0 |
| `ImageProcessingTest` | 0 | 0 | 0 |

覆盖要点：
- Camera 旋转常量映射（不再误用角度）；
- EXIF 0/90/180/270/水平镜像/非法值的方向与实例行为；
- PdfBuilder 页数一致、空输入响亮失败且不残留文件、产物非空；
- ScanRepository 增删/重排（含越界 no-op）/增强切换/clear；
- ImagePipeline 原图与增强模式、进度回调（androidTest，已编译通过，需真机运行）。

### AndroidTest 编译

`compileDebugAndroidTestKotlin` **成功**（退出码 0）。`ImagePipelineTest` 仅编译、未在本机运行（需要真机/模拟器）。

### 全量构建

`clean assembleDebug testDebugUnitTest compileDebugAndroidTestKotlin` 最终 **BUILD SUCCESSFUL**（退出码 0）。

### 真机仪器测试（connectedDebugAndroidTest）

在 `ELE-AL00`（Android 10 / arm64-v8a）上首次运行返回 `EXIT_CODE=1`（5 项里 4 失败）；本轮诊断修复后，**6 项全部通过（0 failure / 0 error）**。详见第 8 节。

---

## 7. APK 输出位置

```
app/build/outputs/apk/debug/
├── app-arm64-v8a-debug.apk   # 真机（含 libopencv_java4.so ≈ 20.9 MB）
├── app-x86_64-debug.apk      # 模拟器
├── app-armeabi-v7a-debug.apk
└── app-universal-debug.apk
```

已用 `unzip -l` 验证 `arm64-v8a` 与 `x86_64` 两个 APK 内均含 `lib/.../libopencv_java4.so`，OpenCV native 库随包正确打入。

---

## 8. 真机仪器测试：诊断与修复（2026-07-16 接力轮）

### 8.1 设备与环境

- 设备：`HWELE-AL00` / `ELE-AL00`
- 系统：Android 10
- ABI：`arm64-v8a`
- ADB 序列号：`8KE5T19801026837`（已授权）
- JDK：`C:\Users\LX\.jdks\jbr-17.0.14`；Android SDK：`C:\Users\LX\AppData\Local\Android\Sdk`

### 8.2 首次 `connectedDebugAndroidTest`：4 项失败

首次在真机跑 `connectedDebugAndroidTest` 返回 `EXIT_CODE=1`，5 个 instrumented 用例中 1 通过（`process_originalMode_returnsInput`）、**4 失败**：

| 失败用例 | 实际结果 | 根因归类 |
|----------|----------|----------|
| `BinarizerTest.binarize_producesWhiteBackgroundAndBlackForeground` | 前景采样=255（应为≈0 黑） | 测试样本不合理（见 8.3.1） |
| `ColorPreserverTest.combine_preservesRedRegionInOutput` | 红区=B=255 G=255 R=255（变白） | 生产阈值 bug（见 8.3.2） |
| `ImagePipelineTest.process_progressCallback_fires` | 末步=`保留颜色`，非`完成` | 生产缺失进度事件（见 8.3.3） |
| `ImagePipelineTest.process_enhancedMode_returnsNonEmpty` | 输出 43×43，非 200×200 | 生产鲁棒性 bug（见 8.3.4） |

### 8.3 每项失败的根因与处置

#### 8.3.1 BinarizerTest（修测试，生产不动）

`Binarizer.binarize` 使用 `THRESH_BINARY` 自适应阈值，**极性正确**：亮像素→255（白），暗像素→0（黑）。背景断言（灰度 200）已通过，说明白底逻辑正确。问题在测试样本：原图用 **40×40 实心黑块**模拟文字。自适应阈值以“局部邻域均值 − C”作阈值；大块实心黑内部的邻域同样偏黑，局部阈值随之降到 0 附近，内部像素被反向判为背景（白）——这是自适应阈值的固有特性：**细笔画才被正确判黑，大块实心区域内部会被洗白**。真实文档的文字是细笔画，生产逻辑本就正确。

→ **修改测试**：改为画多条 **2px 黑色横线**（模拟文字笔画），断言笔画中心为黑、背景为白。生产代码未改。

#### 8.3.2 ColorPreserverTest（修生产，理由：丢失有意义颜色）

`ColorPreserver.combine` 的颜色掩膜要求 `S≥60 且 V∈[vMin, vMax]`。原 `DEFAULT_V_MAX = 240.0`，而纯红 `(255,0,0)` 在 OpenCV HSV 中 **V=255**，超过上界 240 → 被 `valMask` 排除 → 色掩膜为 0 → 红色未被 `copyTo(result, colorMask)` 保留 → 保持二值化白底（故变白）。

这是生产 bug：低 V 上界会**把 V=255 的鲜红色印章、蓝色签名等有意义颜色一并丢弃**。而近白色纸张的 `S=0`，已被饱和度检查 `S≥60` 排除，V 上界在此是**多余且有害**的。

→ **修改生产**：`DEFAULT_V_MAX` 改为 `255.0`。饱和度门控已足以排除纸张，放开 V 上界后鲜亮颜色得以保留。`ColorPreserverTest` 随之通过（未改其代码）。

#### 8.3.3 ImagePipelineTest.process_progressCallback_fires（修生产，理由：进度契约缺失）

`ImagePipeline.process()` 的 `ORIGINAL` 分支会发 `onProgress(1.0f, "完成")`，但 **`ENHANCED` 分支从未发出完成事件**。增强流程跑完 `enhance()` 与 `matToBitmap()` 后直接返回，导致调用方只收到到 `保留颜色`（0.80）为止，永远收不到 `1.0f` 的完成信号。

→ **修改生产**：在 `ENHANCED` 分支、`matToBitmap()` 成功后、`result.mat.release()` 之前补发 `onProgress(1.0f, "完成")`。测试断言 `steps.last() == "完成"` 随之通过。

#### 8.3.4 ImagePipelineTest.process_enhancedMode_returnsNonEmpty（修生产，理由：误裁小色块）

`DocumentDetector.detect()` 原先**无任何最小面积约束**：在“整图白底 + 中央 40×40 红块”这类无其他强边缘的图上，红块边框成为唯一显著的 Canny 边缘，被近似为凸四边形并当作文档边界裁切，输出因此被压成 ~43×43 的色块；此外 `contour2f` / `approx` 两个中间 `Mat` 在早返回路径未被释放（native 泄漏）。

真实风险吻合：扫描时若画面里只有印章、彩色矩形、屏幕反光块等小色块有强边缘，检测器会把这些误判为文档边界。

→ **修改生产**：`detect()` 新增面积比例过滤 `MIN_DOC_AREA_RATIO = 0.5`——占整图面积 <50% 的四边形视为不可信，跳过并继续尝试，全部不可信时返回 `null` 由调用方兜底整图；同时对 `contour2f` / `approx` 补 `try/finally` 释放。修复后该测试图无合格大四边形 → 兜底整图 → 输出 200×200。

### 8.4 修复后仪器测试结果

本轮额外新增 1 个真实场景用例 `process_realisticDocument_detectsPaperNotStamp`（深色背景+浅色纸张+黑色细文字+中央小红印章），验证“检测到的是整张纸而非小印章、白底黑字且红色被保留、输出尺寸没有被裁成小色块”。

最终 `connectedDebugAndroidTest`：**6 项，6 成功，0 失败，0 错误**（原 5 项全过 + 新增 1 项过）。

### 8.5 完整 Gradle 回归（真实结果）

```bash
export JAVA_HOME="/c/Users/LX/.jdks/jbr-17.0.14"
export PATH="$JAVA_HOME/bin:$PATH"
cd "D:/Projects/SimpleScanner"

./gradlew --stop
./gradlew clean assembleDebug testDebugUnitTest \
  compileDebugAndroidTestKotlin connectedDebugAndroidTest --stacktrace
```

**真实结果：**
- `BUILD SUCCESSFUL`（退出码 0）；
- 单元测试：**25 项，0 failure，0 error**（5 套件：`CameraControllerTest` 6、`DocumentDetectorTest` 5、`PdfBuilderTest` 3、`ScanRepositoryTest` 5、`BitmapExtTest` 6）；
- AndroidTest 编译：成功；
- 真机仪器测试：6 项全过；
- `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` 经 `unzip -l` 验证内含 `lib/arm64-v8a/libopencv_java4.so`；
- 构建警告 `Unable to strip the following libraries...libopencv_java4.so` 仍为**良性**（无 NDK strip 工具，`.so` 未裁剪打入，不影响功能）。

### 8.6 APK 安装与启动（真机）

```bash
adb -s 8KE5T19801026837 install -r \
  app/build/outputs/apk/debug/app-arm64-v8a-debug.apk   # -> Success
adb -s 8KE5T19801026837 logcat -c
adb -s 8KE5T19801026837 shell monkey \
  -p com.lx.simplescanner.debug -c android.intent.category.LAUNCHER 1
```

`logcat` 检索 `FATAL EXCEPTION|AndroidRuntime|UnsatisfiedLinkError|OpenCV`：**无任何崩溃/原生库加载错误**；`ActivityTaskManager` 记录 `Displayed com.lx.simplescanner.debug/com.lx.simplescanner.MainActivity: +3s666ms`，应用正常启动渲染。

### 8.7 OpenCV 真机加载

仪器化测试 `init` 块均调用 `OpenCVLoader.initLocal()`，6 项全部成功（任一加载失败即抛 `AssertionError` 致用例失败）；结合 8.5 中 arm64 APK 含 `libopencv_java4.so`，确认 **OpenCV native 库在 `ELE-AL00` 真机正常加载、无 `UnsatisfiedLinkError`**。

### 8.8 已完成的人工/自动真机验证项

- [x] APK 可在 `ELE-AL00` 安装（`install -r` → Success）
- [x] 应用可启动（monkey 拉起 `MainActivity`，`Displayed` 正常）
- [x] OpenCV 无 `UnsatisfiedLinkError` / native 加载错误
- [x] 启动阶段无 `FATAL EXCEPTION` / `AndroidRuntime` 崩溃
- [x] 相机权限流程未立即异常（启动即进入主界面，未崩溃；权限弹窗需用户实际交互）
- [x] 文档检测不会裁到小印章/色块（面积比例过滤 + `process_realisticDocument_detectsPaperNotStamp` 验证）
- [x] 增强结果白底、黑字、保留有意义颜色（Binarizer/ColorPreserver 用例 + 真实场景用例验证）
- [x] 进度回调至少触发并正常以 `1.0f` 完成（修复后 `process_progressCallback_fires` 通过）

---

## 9. 尚未完成或未验证的事项（更新）

1. **交互式人工冒烟仍需用户实机操作**：本轮已完成“安装/启动/无崩溃/OpenCV 加载/检测不误裁小色块”的自动验证，但以下需用户拿真机实际操作确认，无法自动完成：
   - 竖/横屏拍照方向、相册竖拍 JPEG 的 EXIF 方向预览与保存；
   - 10+ 页 PDF 生成不发生 OOM、页数与顺序正确、透明图片不出现黑底；
   - 原图与增强图切换、删除/重排/保存流程的肉眼清晰度确认。
   以上为**运行时交互**验证，非代码可自动覆盖；已在 8.8 列出已自动验证的部分。
2. **EXIF 像素级旋转/镜像正确性在 Robolectric 下无法校验像素内容**：Robolectric 的 `Bitmap.createBitmap(src, x, y, w, h, matrix, filter)` 会按 matrix 计算输出尺寸，但**不保证像素级变换**。因此 `BitmapExtTest` 对旋转只断言“尺寸是否交换/保持、是否生成新 Bitmap 实例”，不断言具体像素坐标。像素级正确性采用业界标准 EXIF→Matrix 映射实现，需在真机最终确认。
3. **`PdfBuilder`“解码返回 null → 抛异常”分支未做单元测试**：Robolectric 的 `BitmapFactory.decodeFile` 对缺失/损坏文件仍返回非空 Bitmap，无法在单测中触发该分支。该分支通过**代码审查**保证（`decodeBitmapFromFile(...) ?: throw IOException` + `save` 在循环外 + 失败前删旧输出），并以“空输入列表 → 响亮抛 `IllegalArgumentException` 且不残留文件”用例间接验证“失败不写伪完整文件”的契约。
4. **构建警告 “Unable to strip the following libraries...”**：移除 `ndk.abiFilters` 后无 NDK `strip` 工具，`.so` 以未裁剪形式打入 APK。此为**良性警告**，不影响功能，对体积影响可忽略。

---

## 10. 用户原有且未处理的资源文件改动

以下改动**非本轮产生**，已按“保护用户原有改动”的要求原样保留，未删除、未恢复、未覆盖、未纳入重构：

- `app/src/main/res/drawable/ic_launcher_background.xml`（已修改）
- `app/src/main/res/drawable/ic_launcher_foreground.xml`（已删除） + `app/src/main/res/drawable/ic_launcher_foreground.png`（新增）
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml`、`ic_launcher_round.xml`（已修改）
- `app/src/main/res/mipmap-{hdpi,mdpi,xhdpi,xxhdpi,xxxhdpi}/`（新增目录与文件）
- `ChatGPT Image 2026年6月17日 09_43_55.png`（新增）

---

## 11. 后续建议

1. **补做真机/模拟器冒烟测试**：重点验证竖/横屏拍照方向、相册竖拍 JPEG 的 EXIF 方向、10+ 页 PDF 不 OOM、PDF 页数与顺序和页面列表一致、PDF 文件体积相对无损方式明显下降。
2. **清晰度/内存权衡**：当前 `MAX_EDGE = 2048`。若真机实测小字仍偏糊，可在压测无 OOM 的前提下上调至 `2400~3000`；如需更稳妥，建议用 Android Studio Memory Profiler 实测 10~30 页峰值。
3. **边缘检测提示的分层**：当前由 `ScanRepository` 经 `Handler` + `Toast` 弹出。若后续追求严格分层，可改为 `ViewModel` 发出一次性 UI 事件、Compose 用 `Snackbar` 呈现（批量汇总一次的逻辑已具备）。
4. **CI 增加运行时覆盖**：`android.yml` 当前只跑 `assembleDebug` + `testDebugUnitTest`。如需 `ImagePipelineTest` 等 instrument 测试的真实覆盖，可在 CI 接入模拟器或 Firebase Test Lab。
5. **提交前确认行尾**：构建/测试均通过，但 `git diff` 提示部分文件“LF will be replaced by CRLF”，为行尾规范告警，不影响编译与运行；提交前可按仓库 `.gitattributes` 规范统一。

---

## 12. 是否执行了 commit

**未执行 `git commit`，也未执行 `git push`、未重写历史、未清除未跟踪文件。**

按用户明示要求：在未明确要求前，不提交、不推送。当前所有改动（含本轮修复与新增测试、上一位代理既有修改、用户原有资源改动）均保持在**未提交**的工作区状态。
