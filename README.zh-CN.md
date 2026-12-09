# Random Background Image

**[English](README.md)** | **简体中文**

一个轻量级 JetBrains IDE 插件：为编辑器设置自定义背景图片并自动轮换——核心设计目标是**极低的内存占用**。

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/36818?label=JetBrains%20Marketplace)](https://plugins.jetbrains.com/plugin/36818-random-background-image)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/36818)](https://plugins.jetbrains.com/plugin/36818-random-background-image)
![Platform](https://img.shields.io/badge/platform-IntelliJ%202025.2%2B-blue)
![Java](https://img.shields.io/badge/bytecode-Java%2021-orange)
![License](https://img.shields.io/badge/license-MIT-green)

## 功能特性

- **图片路径**：支持单个图片文件或文件夹（可选递归子文件夹）
- **轮换顺序**：随机洗牌（一轮内不重复）或按文件名顺序循环
- **轮换间隔**：精确到秒（1–86400 秒）
- **透明度**：0–100% 可调
- **应用范围**：仅编辑区 / 整个 IDE 窗口 / 编辑区 + 窗口
- **"Next Background Image"动作**：编辑器右键菜单、编辑器选项卡右键菜单、View 菜单
- **支持格式**：PNG、JPG、GIF、BMP、**WebP**
- IDE 重启后自动恢复轮换
- **闲置自动暂停**：无键鼠输入满 10 分钟即暂停轮换（覆盖锁屏与睡眠场景），回来后自动接续——IDE 挂机过夜不再产生无谓的 GPU/内存开销
- 损坏或已删除的文件自动跳过，轮换不中断

## 安装

**从 JetBrains 插件市场安装（推荐）**

1. `设置` → `插件` → `Marketplace` 标签页
2. 搜索 **Random Background Image** → `安装`
   （或从[插件市场页面](https://plugins.jetbrains.com/plugin/36818-random-background-image)安装）
3. 重启 IDE

通过市场安装的版本可在 IDE 内自动接收更新提醒。

**手动安装**

1. 从 [Releases](../../releases) 下载 `random-background-image-1.0.1.zip`（或自行构建，见下文）
2. `设置` → `插件` → ⚙ → `从磁盘安装插件…` → 选择 zip 文件
3. 重启 IDE

安装后在 `设置` → `外观与行为` → `Random Background Image` 中配置。

## 使用说明

打开 `设置` → `外观与行为` → `Random Background Image`：

| 选项 | 说明 |
|---|---|
| Enable background rotation | 总开关 |
| Image path | 单个图片文件，或包含图片的文件夹 |
| Include subfolders | 递归扫描子文件夹 |
| Random order | 随机洗牌播放（每张图在一轮中恰好出现一次）；不勾选则按文件名顺序循环 |
| Rotation interval (seconds) | 轮换间隔秒数 |
| Opacity (%) | 0 = 完全透明（不可见），100 = 完全不透明。建议 10–30 |
| Apply to | 仅编辑区 / 整个 IDE 窗口 / 编辑区 + IDE 窗口 |

在编辑器中右键（或在编辑器选项卡上右键）→ **Next Background Image** 可立即切换到下一张。

## 为什么内存占用极低

同类插件在轮换时按原图全分辨率解码——一张 2400 万像素的照片每次解码要占用约 96 MB 堆内存，导致每次轮换都引发 GC 抖动。本插件从机制上彻底避免了这个问题：

1. **预缩放**：每张原图只在首次使用时缩放到屏幕分辨率一次（使用 ImageIO 子采样解码，首次解码也不会分配全尺寸位图），写入磁盘缓存。缓存跨 IDE 重启复用，原图内容变化时自动失效重建。
2. **预取**：播放队列中的下一张图片提前在后台线程解码完成，轮换时刻的图像处理成本约为 0 ms。
3. **平台渲染管线**：插件本身不做任何绘制。它只把预缩放后小图的路径写入平台原生的背景图属性——与 IDE 内置"背景图像"功能完全相同的、经过长期验证的 GPU 加速管线负责缩放、HiDPI 和多窗口渲染。

实际效果：轮换一张 6000×4000 的照片仅需 **0–1 ms**，多次轮换后堆内存无任何净增长。

## 兼容性

- IntelliJ 平台 **2025.2（build 252）及更新版本**——GoLand、IntelliJ IDEA、CLion、PyCharm、WebStorm 及其他基于 IntelliJ 平台的 IDE
- 插件字节码目标为 Java 21，与所有受支持 IDE 自带的 JetBrains Runtime 兼容

## 从源码构建

要求：JDK 21+（JDK 25 也可作为 Gradle 启动 JVM；若本机没有 JDK 21，toolchain 会自动下载）。

```bash
./gradlew test          # 运行单元测试
./gradlew buildPlugin   # 产出 build/distributions/random-background-image-*.zip
./gradlew runIde        # 启动安装了本插件的沙箱 IDE
```

默认下载 IntelliJ Community 2025.2 作为编译目标（缓存于 Gradle home）。如需对本机已安装的 IDE 编译，编辑 `build.gradle.kts`，改用注释中给出的 `local(...)` 方式。中国大陆开发者可取消两个构建文件中镜像仓库的注释以加速下载。

## 工作原理

```
扫描文件夹 → 洗牌生成播放顺序 → [后台线程]
    解码（子采样）→ 缩放至屏幕尺寸 → 磁盘缓存（PNG/JPG）
    → 向 PropertiesComponent 写入平台 spec "路径,透明度,SCALE,CENTER"
    → IdeBackgroundUtil.repaintAllWindows()
```

单线程调度器独占所有可变状态（actor 模型），任意时刻只存在一个定时器——设置变更时先取消再重建，规避了同类插件常见的定时器泄漏叠加 bug。损坏文件在数次尝试后跳过，不影响轮换循环。

## 许可证

[MIT](LICENSE)
