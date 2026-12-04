# Random Background Image 插件设计文档

日期：2026-12-04
状态：已确认核心决策（应用范围=设置可选默认编辑器；技术方案=平台管线+预缩放）

## 1. 目标与需求

为 JetBrains 系 IDE（GoLand/CLion/IDEA/PyCharm/WebStorm 等）提供编辑器背景图片自定义功能：

- 自定义背景图片路径（单个文件 **或** 文件夹）
- 可选随机播放路径下所有图片（不勾选则按文件名顺序循环）
- 自定义轮换间隔，精确到秒
- 自定义背景透明度（0–100%）
- 应用范围可选：仅编辑器 / 整个 IDE 窗口 / 两者（默认仅编辑器）
- **核心约束：完全实现功能的前提下，尽可能降低运行时内存占用**

非目标（YAGNI）：网络图片 URL、动图 GIF 动画、SVG、淡入淡出过渡、按项目配置、图片位置/翻转等高级排版（固定 SCALE + CENTER，即等比裁剪铺满居中——这是唯一视觉上合理的默认）。

## 2. 关键平台机制（已从本机 GoLand 263 / CLion 252 反编译验证）

- 平台原生背景管线：向应用级 `PropertiesComponent` 写入 key `idea.background.editor` / `idea.background.frame`，值为 spec 字符串：`路径,透明度整数(0-100),SCALE,CENTER`（枚举名，两个版本一致）
- 平台的 `MyImagePainter` 在每次绘制前检查 spec 是否变化，变化则在**后台线程**异步解码并重绘；绘制走 `VolatileImage` GPU 加速缓存，支持 HiDPI
- `IdeBackgroundUtil.repaintAllWindows()` 为公开 API：触发全局重绘
- 平台图片缓存为弱引用 Map（`createWeakValueMap`），不会永久泄漏，**但按原图全分辨率解码**——24MP 照片解码后约 96MB 堆内存，轮换快时 GC 抖动大。这是同类插件内存问题的根源，也是本设计预缩放方案的核心动机

## 3. 技术方案（已确认方案 A）

插件不写任何绘制代码，只做三件事：**扫描、预缩放、按时轮换写 spec**。绘制完全交给平台久经测试的管线。

```
图片文件夹/文件
   │  ImageScanner（后台扫描、过滤、排序）
   ▼
有序图片列表 ──shuffle-bag（随机模式，一轮不重复）──┐
   │                                                │
   ▼                                                ▼
ScaledImageCache                       RotationService（单线程调度）
原图 →子采样解码→ 屏幕尺寸 PNG           每 N 秒：取下一张 → 确保已预缩放
磁盘缓存（跨重启复用）        ────────→   → 写 spec → repaintAllWindows()
```

### 内存优化三层设计

1. **磁盘缓存预缩放**：原图一次性缩放到目标尺寸（所有显示器中最大的物理分辨率，长边 capped），存入 `systemPath/random-background/cache/<hash>.png`；hash = 源路径+size+mtime+目标尺寸。跨 IDE 重启复用
2. **子采样解码**：解码时用 `ImageReadParam.setSourceSubsampling(n,n)` 先做整数倍降采样，再双线性精细缩放到目标尺寸。单张处理峰值内存从 ~96MB 降到 ~10–20MB，且全部在后台线程
3. **轮换热路径零成本**：平台加载的是屏幕尺寸小图（1080p ARGB ≈ 8MB，弱引用快速回收）；定时器任务本身只写一个字符串 + repaint，常驻内存 ≈ 0。缓存 LRU 上限 500MB / 超出删最旧

### 健壮性设计（针对同类插件已知 bug）

| 同类插件 bug | 本设计对策 |
|---|---|
| 定时器泄漏叠加、图片乱跳 | 单一 `ScheduledExecutorService`，任何设置变更先 `shutdownNow` 再重建；`RotationService` 持有唯一任务句柄 |
| spec 格式过时（序号 vs 枚举名） | 已验证 252/263 格式一致，写枚举名；编译目标固定 classpath 防止漂移 |
| EDT 同步解码大图冻结 UI | 全部解码/缩放/扫描在后台线程；spec 切换由平台自身异步加载 |
| 文件被删除后 NPE/轮换中断 | 解码失败跳过该张继续下一张；每次轮换前重新校验文件存在性；连续失败有上限防死循环 |
| 重启后轮换不恢复 | Application 级 `StartupActivity` 读取持久化状态自动恢复 |
| 大图 heap 压力 | 见上方三层内存优化 |

## 4. 模块划分

| 模块 | 职责 | 备注 |
|---|---|---|
| `BackgroundSettings` | 应用级 `PersistentStateComponent`，字段：enabled, imagePath, recursive, randomOrder, intervalSeconds, opacity, scope | 存 `randomBackground.xml` |
| `ImageScanner` | 路径(文件/文件夹)→有序图片文件列表；过滤扩展名 png/jpg/jpeg/gif/bmp/webp；递归可选 | 纯逻辑，可单测 |
| `ShuffleBag` | 洗牌遍历迭代器：一轮不重复，耗尽后重新洗牌；顺序模式退化为循环索引 | 纯逻辑，可单测 |
| `ScaledImageCache` | 预缩放管线 + 磁盘缓存 + LRU 清理；子采样解码 | 可单测 |
| `RotationService` | 应用级 Service：调度器生命周期、轮换执行、预取下一张、spec 写入、scope 映射（editor/frame/both → 写/清两个 key） | 核心 |
| `SettingsConfigurable` | 设置 UI（Kotlin UI DSL），Apply 后立即通知 RotationService 重建 | UI |
| `NextImageAction` | 编辑区右键菜单+编辑器选项卡右键菜单+View 菜单"立即切换下一张"，可绑快捷键 | 小巧 |
| `RotationStartupActivity` | IDE 启动恢复轮换 | 小巧 |

## 5. 设置界面

`Settings → Appearance & Behavior → Random Background Image`（中文文案）：

- ☑ 启用背景图轮换
- 图片路径（文件或文件夹）：`[输入框][浏览…]`
- ☑ 包含子文件夹
- ☑ 随机顺序播放
- 轮换间隔（秒）：spinner 1–86400，默认 300
- 不透明度（%）：spinner 0–100，默认 15（注明：数值越大图片越明显）
- 应用范围：下拉 [仅编辑器 / 整个 IDE 窗口 / 编辑器+整个窗口]，默认仅编辑器
- Apply 后立即生效；附"立即切换下一张"按钮便于调试

## 6. spec 写入逻辑

- scope=editor：写 `idea.background.editor`，清空 `idea.background.frame`
- scope=frame：反之
- scope=both：两个都写同一 spec
- 禁用/路径无效：两个 key 都移除 + repaint（恢复原样）
- 单文件路径：轮换列表只有一项，定时器依然运行但每次同图（效果=固定背景，逻辑零分支）

## 7. 构建与兼容性

- Kotlin + Gradle + IntelliJ Platform Gradle Plugin 2.x
- 编译目标：本机 `E:\GoLand 2026.3`（`local()` 本地 IDE，免下载平台包）
- `since-build = 252`，覆盖用户本机全部 IDE（CLion 2025.2.5 / IDEA 2025.2 / PyCharm 2025.3.3 / WebStorm 2025.3 / GoLand 2026.3）
- 字节码目标 Java 21（2025.x 跑 JBR 21；2026.3 跑 JBR 25 向下兼容）
- Gradle 使用 wrapper（本机无全局 gradle）

## 8. 测试与验证

单元测试（JUnit）：
- ImageScanner：扩展名过滤、递归开关、排序稳定、空目录/不存在路径
- ShuffleBag：一轮内不重复、全遍历、重新洗牌
- ScaledImageCache：hash key 稳定、mtime 变化重新生成、子采样解码结果尺寸正确、LRU 清理
- spec 格式生成

实测验证（Gradle `runIde` 沙箱 + 本机 GoLand）：
1. 准备含 ~20 张混合尺寸图片的测试文件夹（含超大图、损坏文件、非图片文件）
2. 功能：设置保存/重启恢复、按秒精确轮换、透明度滑块生效、范围切换生效、随机/顺序模式、手动下一张
3. 内存：`jcmd <pid> GC.heap_info` 轮换前后对比，确认 heap 无持续增长（对照组：直接指向原图的 naive 方式）
4. 兼容性：CLion 2025.2.5 上抽查运行
