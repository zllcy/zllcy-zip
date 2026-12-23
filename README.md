<p align="center">
  <img src="docs/images/logo.png" width="88" alt="ZLLCY ZIP 应用图标">
</p>

<h1 align="center">ZLLCY ZIP</h1>

<p align="center">
  Windows 桌面压缩 / 解压工具<br>
  支持常见压缩格式的创建、解压与浏览 · 常用解压密码库 · 文件关联与右键快捷操作
</p>

<p align="center">
  <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square&logo=openjdk&logoColor=white">
  <img alt="JavaFX 21.0.13" src="https://img.shields.io/badge/JavaFX-21.0.13-5A29E4?style=flat-square">
  <img alt="Maven 3.6+" src="https://img.shields.io/badge/Maven-3.6%2B-C71A36?style=flat-square&logo=apachemaven&logoColor=white">
  <img alt="Platform Windows" src="https://img.shields.io/badge/Platform-Windows-0078D4?style=flat-square&logo=windows&logoColor=white">
</p>

ZLLCY ZIP 是一款基于 JavaFX 21 与 JDK 21 的 Windows 桌面压缩 / 解压工具。支持 ZIP、7Z、RAR、TAR.* 等常见格式的解压与压缩包内浏览，支持 ZIP、7Z、TAR.* 等格式的创建与 AES-256 加密；内置常用解压密码库，使用 Windows DPAPI 加密保存；可按后缀设置默认打开程序，也可独立启用资源管理器右键压缩和解压菜单。界面提供类资源管理器的文件浏览、后台任务队列与拖拽操作。

## 界面预览

<p align="center">
  <a href="docs/images/preview.png">
    <img src="docs/images/preview.png" width="100%" alt="ZLLCY ZIP 主界面">
  </a>
</p>

<p align="center"><sub>主界面：工具栏、地址栏、快捷访问 / 磁盘侧栏与文件列表；点击图片可查看大图</sub></p>

## 功能特性

### 解压

- **支持格式**：ZIP / ZIPX / JAR / 7Z / RAR（含 RAR5）/ TAR / TAR.GZ / TAR.BZ2 / TAR.XZ / TAR.ZST / GZ / BZ2 / XZ / ZST / ISO / CAB / ARJ / LZH / WIM / CPIO / RPM / CHM / XAR / UDF / LZMA。按文件头魔数自动识别格式，不完全依赖扩展名。
- **压缩包内浏览**：双击直接进入“压缩包模式”，支持子目录、面包屑导航、前进 / 后退、搜索过滤，显示原始大小、压缩后大小、修改时间、类型与加密标记。
- **解压方式**：
  - **解压到…**：选择目标目录、冲突策略等完整选项。
  - **解压到当前文件夹**：直接解压到压缩包所在目录。
  - **智能解压**：压缩包仅含单个顶层文件夹或为单文件压缩格式时直接解压到当前文件夹，否则解压到同名文件夹。
  - **右键快速解压**：主界面右键与资源管理器右键均可触发。
- **同名冲突处理**：每次询问时可选择覆盖 / 跳过 / 重命名 / 取消；同名文件夹冲突同样可整体重命名（如 `文件夹 (1)`）后解压其中全部内容。也可在“设置”中预先配置默认冲突处理方式（每次询问 / 直接覆盖 / 跳过 / 自动重命名），配置后解压时自动生效。
- **压缩包测试**：校验完整性，加密包会先走密码校验流程。
- **单文件与复合格式**：`.gz / .gzip / .bz2 / .bzip2 / .xz / .zst` 直接解压为原文件；`.tar.gz` 等复合格式自动识别为 tar 归档。

### 压缩

- **可创建格式**：ZIP、7Z、TAR、TAR.GZ、TAR.BZ2、TAR.XZ、TAR.ZST、GZ、BZ2、XZ、ZST。
- **压缩级别**：存储（仅 ZIP / 7Z）、最快、较快、标准、较好、极限。
- **加密**：ZIP 使用 AES-256（解压兼容 ZipCrypto 与 AES-128/256）；7Z 使用 AES-256，支持“同时加密文件名”。
- **批量操作**：支持多选文件 / 文件夹混合打包、拖拽到窗口触发压缩，输出文件名自动去重（`name (1).zip`）。

### 常用解压密码库

- 打开或解压加密压缩包时，**优先自动尝试密码库中已保存的密码**（按最近使用 / 使用次数排序），全部失败才弹出输入框。
- 输入密码对话框默认勾选“记住密码，验证成功后保存到常用密码库”，仅在验证成功后写入，避免保存错误密码。
- 解压成功后自动记住密码，并在本次会话内缓存，无需重复输入。
- 密码管理（`Ctrl+M`）：搜索、新增、编辑、删除、复制密码、查看使用次数与最近使用时间。
- **安全存储**：密码库位于 `~/.zllcy-zip/vault.dat`，使用 **Windows DPAPI**（`CryptProtectData`，仅当前 Windows 用户可解密）加密；非 Windows 或 DPAPI 不可用时回退为 AES-256-GCM（密钥为同目录 `vault.key`，需自行保护）。磁盘上不保存明文密码。

### 文件关联与右键快捷操作（Windows）

- 首次配置且尚无关联时，默认勾选常用格式。点击“默认打开”下的“关联常用”可恢复预设，点击“保存”后生效，不影响右键解压列。

- 在 **工具 → 文件关联…** 或 **设置 → Windows 资源管理器 → 文件关联…** 中，按后缀分别勾选“默认打开”和“右键解压”，然后点击“保存”。两列均可全选或取消全选。可关联的后缀：

  `.zip / .zipx / .jar / .7z / .rar / .tar / .tgz / .gz / .gzip / .bz2 / .bzip2 / .tbz / .tbz2 / .xz / .txz / .zst / .zstd / .tzst / .iso / .cab / .arj / .lzh / .lha / .wim / .cpio / .rpm / .chm / .xar / .udf / .lzma`

- **仅写入当前用户**：所有注册表修改位于 `HKCU`，无需管理员权限；取消关联时自动恢复关联前的默认程序，并备份 / 恢复 Windows 10/11 的 `UserChoice` 与 `UserChoiceLatest` 记录。
- **默认打开程序**：关联后双击压缩包直接以 `"ZLLCY ZIP.exe" "%1"` 打开，不再弹出“打开方式”选择框；文件图标变为 ZLLCY ZIP 图标。
- **Windows 11 24H2+**：通过带有效哈希的 `UserChoiceLatest` 直接写入默认选择；旧版 Windows 若仍弹出“打开方式”询问，选择 **ZLLCY ZIP** 并点击“始终”即可。

#### 资源管理器右键菜单

| 右键对象 | 菜单项 | 说明 |
| --- | --- | --- |
| 压缩包 | **解压文件…** | 打开完整解压选项对话框 |
| 压缩包 | **解压到当前文件夹** | 直接解压到压缩包所在目录 |
| 压缩包 | **智能解压** | 自动判断是否建立同名文件夹 |
| 任意文件 / 文件夹 | **压缩为 ZIP** | 直接生成 ZIP 到同目录 |
| 任意文件 / 文件夹 | **添加到压缩包…** | 打开完整压缩选项对话框 |

- 快捷操作**不打开软件主界面**，仅在屏幕中央显示轻量进度卡片（当前文件、进度百分比与关闭 / 取消按钮），完成后自动退出。
- Windows 11 新式右键菜单中，这些操作位于 **显示更多选项**。
- 只修改“右键解压”列会保留原有文件图标和默认打开方式。文件和文件夹的右键压缩操作可在列表下方单独开关。

### 文件管理

- 左侧快捷访问（桌面 / 下载 / 文档 / 图片 / 音乐 / 视频 / 用户主目录）与磁盘列表；地址栏可直接输入路径（支持 `压缩包路径` 形式定位到压缩包内）。
- 新建文件夹、重命名、删除（可配置删除前确认）、复制路径、属性查看、文件搜索、拖拽打开 / 压缩。
- 主界面右键菜单提供与资源管理器一致的快捷操作：
  - 压缩包：解压到… / 解压到当前文件夹 / 智能解压 / 测试压缩包
  - 任意文件或文件夹：压缩为 ZIP / 添加到压缩包…
- 后台任务面板：解压 / 压缩 / 测试均为后台任务，显示进度、当前文件、百分比，可单个取消或全部取消。

### 设置

保存在 `~/.zllcy-zip/config.json`，包括：解压后打开目标文件夹、自动尝试密码库中的密码、验证成功后自动保存密码、显示隐藏文件、删除前确认、保留文件时间戳、界面主题（浅色 / 深色 / 跟随系统）、默认冲突处理方式，以及记住上次目录 / 解压目录 / 压缩格式与窗口大小、最大化状态。主题也可通过“视图 → 主题”或工具栏右侧按钮切换，选择“跟随系统”时会随 Windows 的浅色 / 深色模式自动变化。

## 支持格式

| 能力 | 格式 |
| --- | --- |
| 解压与浏览 | ZIP、ZIPX、JAR、7Z、RAR（含 RAR5）、TAR、TAR.GZ、TAR.BZ2、TAR.XZ、TAR.ZST、GZ、BZ2、XZ、ZST、ISO、CAB、ARJ、LZH / LHA、WIM、CPIO、RPM、CHM、XAR、UDF、LZMA |
| 创建 | ZIP、7Z、TAR、TAR.GZ、TAR.BZ2、TAR.XZ、TAR.ZST、GZ、BZ2、XZ、ZST |
| 加密 | ZIP（AES-256）、7Z（AES-256，可加密文件名） |

## 环境要求

仅从源码运行或自行打包时需要：

- JDK 21
- Maven 3.6+（开发时使用 Maven 3.6.3）

> Windows 上如果 `JAVA_HOME` 指向的不是 JDK 21，请先切换，例如 `export JAVA_HOME="C:/Program Files/Java/jdk-21"`。

## 从源码运行

```bash
# Windows (Git Bash)
export JAVA_HOME="C:/Program Files/Java/jdk-21"

# 运行测试
mvn test

# 打包为可执行 fat jar -> target/zllcy-zip.jar
mvn package

# 直接运行 jar（可选传入要打开的文件夹或压缩包路径）
java -jar target/zllcy-zip.jar
java -jar target/zllcy-zip.jar D:/downloads/sample.zip

# 或者通过 Maven 插件运行
mvn javafx:run
```

## 打包 Windows 可执行文件

需要 JDK 21 和 Maven。脚本会自动查找 JDK 21（`JAVA_HOME` 指向旧版本也没关系，也可以用 `-JdkPath` 指定），使用 Maven 构建后调用 JDK 自带的 `jpackage`，生成内置 Java 运行时的原生 Windows 程序。

双击 `package\package-windows.cmd`，或在项目根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File package\package-windows.ps1
```

默认产物：

- `dist\ZLLCY ZIP\ZLLCY ZIP.exe`：自带 Java 运行时的免安装版本，可整体复制到其他电脑运行，无需安装 JDK、JavaFX 或其他依赖；
- `dist\ZLLCY-ZIP-<版本>-windows-x64.zip`：上述目录的压缩包。

生成 EXE 安装包（需要安装 [WiX Toolset v3](https://github.com/wixtoolset/wix3/releases)，并把它的 `bin` 目录加入 `PATH`）：

```powershell
powershell -ExecutionPolicy Bypass -File package\package-windows.ps1 -Installer
```

安装包输出到 `dist\installer\ZLLCY-ZIP-<版本>.exe`。其他参数：

| 参数 | 作用 |
| --- | --- |
| `-Installer` | 额外生成 EXE 安装包（创建开始菜单 / 桌面快捷方式，可选安装目录） |
| `-NoZip` | 不生成便携版压缩包 |
| `-Console` | 生成带控制台的调试版本，便于查看运行日志 |
| `-JdkPath <目录>` | 指定 JDK 21 根目录 |
| `-MavenPath <路径>` | 指定 `mvn.cmd` 的路径 |

说明：

- 界面显示的版本号（如“关于”中的 `v1.0.0`）由 `AppVersion` 统一从 `pom.xml` 的版本号读取，打包脚本也读取同一版本号；`finalName` 用于应用 jar 名，`main-class` 为 `com.zllcy.zip.Launcher`；
- exe 图标由 `src\main\resources\com\zllcy\zip\images\app-icon-*.png` 合成多尺寸 `.ico`，与界面 / 窗口图标保持一致；
- 精简运行时包含 `java.se`、`jdk.unsupported`（JNA / SevenZipJBinding 所需）、`jdk.charsets`（GB18030 中文文件名编码）、`jdk.localedata` 等模块；
- 便携版与安装版均使用 `%USERPROFILE%\.zllcy-zip` 保存设置与密码库，替换程序不会丢失已有配置；
- 打包前请先关闭正在运行的 ZLLCY ZIP；
- 首次运行如果 Windows SmartScreen 提示「未知发布者」，选择「更多信息」→「仍要运行」即可。

## 键盘快捷键

| 快捷键 | 功能 |
| --- | --- |
| `Ctrl+N` | 新建压缩包 |
| `Ctrl+O` | 打开压缩包 |
| `Ctrl+M` | 密码管理 |
| `Alt+←` / `Alt+→` | 后退 / 前进 |
| `Alt+↑` / `Backspace` | 上一级 |
| `Enter` | 打开选中项（文件夹 / 压缩包 / 目录） |
| `F5` | 刷新 |
| `F2` | 重命名 |
| `Delete` | 删除 |
| `Ctrl+A` | 全选 |
| `Ctrl+F` | 聚焦搜索框 |
| `Ctrl+Shift+N` | 新建文件夹 |
| `Ctrl+Shift+C` | 复制选中项路径 |
| `Esc` | 清除搜索 / 地址栏 / 选择 |

## 数据目录

默认位于用户目录下的 `~/.zllcy-zip/`：

| 文件 | 说明 |
| --- | --- |
| `config.json` | 应用配置 |
| `vault.dat` | 常用解压密码库（DPAPI 加密） |
| `vault.key` | 仅非 Windows / DPAPI 不可用时的回退密钥 |
| `associations.properties` | 关联前的默认程序备份（用于取消关联时恢复） |

## 目录结构

```
src/main/java/com/zllcy/zip/
├── Launcher.java              # 程序入口（绕过 fat jar 的 JavaFX 启动检查）
├── ZipApplication.java        # JavaFX 应用入口（主窗口 / 快捷操作模式调度）
├── core/                      # 格式识别、解压 / 压缩 / 测试服务与后端
│   ├── ArchiveService.java    # 统一门面
│   ├── ArchiveFormat.java     # 支持格式定义与魔数识别
│   ├── ZipBackend.java        # zip4j（ZIP 读写、AES-256）
│   ├── SevenZipBackend.java   # 7-Zip-JBinding（7Z / RAR / ISO / CAB 等）
│   └── StreamBackend.java     # Commons Compress（TAR / GZ / BZ2 / XZ / ZST）
├── password/                  # 密码库（PasswordStore / VaultCrypto / PasswordEntry）
├── settings/                  # 应用设置
└── ui/                        # JavaFX 界面
    ├── MainWindow.java        # 主窗口、列表、右键菜单、快捷操作
    ├── TaskManager.java       # 后台任务与进度
    ├── FileAssociations.java  # Windows 文件关联
    ├── ExplorerMenu.java      # 资源管理器右键菜单注册与移除
    ├── UserChoiceHash.java    # Windows 11 UserChoiceLatest 哈希
    └── dialogs/               # 解压 / 压缩 / 密码 / 设置 / 关联等对话框
src/main/resources/com/zllcy/zip/ui/app.css           # 界面主题样式
src/main/resources/com/zllcy/zip/images/app-icon-*.png # 应用图标（窗口与打包 exe 共用）
docs/images/                 # README 应用图标与界面预览图
package/
├── package-windows.cmd        # 双击运行的 Windows 打包入口
└── package-windows.ps1        # jpackage 打包脚本（便携版 / ZIP / 可选安装包）
```

## 已知说明

- 解压路径做了目录穿越（Zip Slip）防护：压缩包内的绝对路径或 `..` 路径会被规范化并限制在目标目录内。
- 通过 fat jar 运行时控制台会打印一条 `Unsupported JavaFX configuration: classes were loaded from 'unnamed module'` 警告，这是 JavaFX 在类路径模式下的正常提示，不影响功能。
- RAR 仅支持解压，不支持创建（RAR 编码格式未公开）。
