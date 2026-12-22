# Fish Installer

安装 Minecraft 1.6.4 + MITE R196 + FishLoader 客户端或独立服务端。安装器使用 Java 17 或更高版本，FishLoader 4.0.1 和 4.0.2 需要 Java 25 或更高版本。

## 安装客户端

1. 在 HMCL 中先安装原版 1.6.4。双击安装器 JAR，或用下方命令启动。
2. 选择含有 `.minecraft` 的游戏目录或直接选择 `.minecraft`。安装器会优先识别 `~/Documents/1.6.4/.minecraft`。
3. 从 Maven 下拉列表选择 FishLoader 正式版，确认版本名称，点击“安装客户端”。已存在的同名版本不会被覆盖。
4. 安装完成后刷新 HMCL，选择新版本并指定 Java 25。启动游戏的 Java 架构应与运行安装器时一致。

```sh
java -jar build/libs/fish-installer-0.1.101.jar
```

也可以在命令行指定目录和版本，使用默认选项安装。

```sh
java -jar build/libs/fish-installer-0.1.101.jar --install "$HOME/Documents/1.6.4" 4.0.2
```

## 安装服务端

1. 在窗口右上角选择「服务端」，点击第一行的「浏览」选择安装目录。可以选择已有文件夹，安装器会在其中按服务端名称创建子目录。
2. 选择 FishLoader 版本并填写服务端名称，确认预览路径后点击「安装服务端」。默认安装到 `~/Documents/FishServer`，不会覆盖已有的非空同名子目录。原版 `server.jar` 默认从 Mojang 下载并校验，也可在「高级选项」中选择本地文件。
3. 进入新建的服务端子目录启动。macOS 和 Linux 运行 `./start.sh`，Windows 运行 `start.bat`。macOS 优先查找所需版本的 Java，其他平台使用 `JAVA_HOME` 或 PATH 中的 Java。控制台输入 `stop` 保存并关闭服务端。

命令行参数直接填写包含服务端名称的完整目标路径。

```sh
# 自动下载
java -jar build/libs/fish-installer-0.1.101.jar --server "$HOME/Documents/FishServer" 4.0.2

# 或指定本地文件
java -jar build/libs/fish-installer-0.1.101.jar --server "$HOME/Downloads/server.jar" "$HOME/Documents/FishServer" 4.0.2
```

R196 服务端需要部分原版服务端缺少的类。安装器优先读取本地 1.6.4 客户端 JAR，找不到时由 mite-patcher 从 Mojang 下载校验。合成的 `MITE-HDS.jar` 保留服务端专用类，使用 R196 补丁补齐游戏类。启动脚本使用清单中的 `mainClass.server`，运行库按所选版本解析，跳过原版服务端内置的旧依赖、客户端桥接包、LWJGL、原生库、资源包和音频资源。服务端目录可以整体移动。安装完成后不会自动开服。

## 运行库和资源

- 从 [ModdedMITE Maven](https://maven.limingzxc.top/repository/maven-releases/org/moddedmite/fishloader/maven-metadata.xml) 获取版本，读取所选主包的 `META-INF/fishloader/runtime.json`。当前支持 schema 1、Minecraft 1.6.4、MITE R196 和 LWJGL 3。
- 按清单添加外部库、同版本桥接包、图形库以及当前平台的原生库。支持 Windows、macOS 和 Linux 的 x64 / ARM64。启动配置独立生成，避免原版旧库和传递依赖。Fish 已内置的库无需额外安装。需要旧模组兼容库时可在高级选项开启。
- 使用 mite-patcher 合成并校验游戏 JAR，原版文件保持不变。复用本地 legacy 资源，缺失的音频从 Mojang 下载。
- 高级选项中的“安装 MITE 资源包”默认勾选，仅安装到共享目录 `.minecraft/resourcepacks/`，保留已有的同名 ZIP 或解压目录。取消勾选后跳过资源包安装。两种情况下都不会在版本目录创建 `resourcepacks/`。若开启版本隔离，请确认启动器能读取共享资源包。
- 客户端安装器在 `.minecraft/.fish-installer` 中缓存补丁并暂存新版本，校验完成后移入 `versions`。依赖和音频保留在共享的 `libraries` 与 `assets` 中。失败后可重试并复用已校验的文件。
- `checksums.properties` 只提供已验证文件的 SHA-256。遇到新版本或新增依赖时使用对应 Maven 仓库的 SHA-1 文件。若新依赖需要额外的仓库，应更新 `Maven.repository`。

## 构建

使用 JDK 17 或更高版本。Windows 下使用 `gradlew.bat`。

```sh
./gradlew test jar
```

生成的 `build/libs/fish-installer-0.1.101.jar` 包含 FlatLaf、Gson 和 mite-patcher，未捆绑游戏、MITE 补丁或 FishLoader。

## 许可证

Fish Installer 的原创代码使用 [MIT 许可证](LICENSE)。

- [图标](src/main/resources/assets/fishloader/icon.png) 来自 [FishLoader](https://github.com/MinecraftIsTooEasy/FishModLoader)，保留上游的 [GPL-3.0-only 许可](src/main/resources/META-INF/LICENSE-FishLoader-icon)。
- [mite-patcher](src/main/resources/META-INF/LICENSE-mite-patcher) 使用 MIT 许可证。FlatLaf、Gson 和 Gradle Wrapper 使用 Apache-2.0 许可证。
- Minecraft、MITE 和 FishLoader 的下载内容分别适用各自的许可。
