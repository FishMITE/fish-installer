# Fish Installer

Fish Installer sets up a FishLoader client or dedicated server for Minecraft 1.6.4 with MITE R196. It automatically downloads the dependencies for your FishLoader version.

The installer runs on Windows, macOS, and Linux (x64 and ARM64) and requires Java 17 or later.

## Usage

Double-click the installer JAR, choose **Client** or **Server**, and select a FishLoader version.

- **Client** — First, install vanilla Minecraft 1.6.4 using any launcher. Select `.minecraft` or its parent directory, then click **Install Client**.
- **Prism Launcher / MultiMC** — Launch a vanilla 1.6.4 instance once, then exit the launcher. Select the instance folder containing `mmc-pack.json` under `instances/`. **Install Client** converts that instance in place and backs up its manifest in `.fish-backup-vanilla-*/`. Duplicate the instance first if you want to keep a playable vanilla copy. Restart the launcher and select Java 25 for FishLoader 4.1.x. To update FishLoader, select the same instance with **Update**.
- **Server** — Select an installation directory, enter a server name, and click **Install Server**. Open the new folder named after your server and run `start.bat` on Windows or `./start.sh` on macOS and Linux.

By default, the installer places the MITE resource pack in `.minecraft/resourcepacks/` for clients and downloads the vanilla `server.jar` from Mojang for servers. In **Advanced Options**, you can skip the resource pack or select a local `server.jar`.

## Command Line

```sh
java -jar fish-installer-0.1.101.jar --install .minecraft 4.0.2
java -jar fish-installer-0.1.101.jar --server FishServer 4.0.2
```

## License

The installer source code is licensed under the [MIT License](LICENSE).
