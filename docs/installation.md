# Install RetrOS and transfer your first game

Your Android device runs the games. The Windows companion is optional and lets you send files over your home network. You can start playing local games without registering an account.

| Device | Download |
|---|---|
| Android 8 or newer | [RetrOS.apk](https://github.com/copperfieldmedia/RetrOS/releases/latest/download/RetrOS.apk) |
| Windows 10 or 11 with x64 app support | [RetrOS Companion setup](https://github.com/copperfieldmedia/RetrOS/releases/latest/download/RetrOS-Companion-Setup-x64.exe) |

## 1. Install on your phone or tablet

1. Open this page in the Android device’s browser and tap **RetrOS.apk** above. An APK is an Android application installer. Let the download finish before opening it.
2. Tap the completed download in your browser or notification. You can also open **Files → Downloads** and tap **RetrOS.apk**.
3. Android may ask whether this particular browser or file manager can install apps. On your own device, select **Settings → Allow from this source**, return to the installation screen, then tap **Install**. After installation you can switch this permission off again under **Settings → Apps → Special app access → Install unknown apps**. Menu names vary by manufacturer. [Google’s Android installation instructions](https://support.google.com/pixelphone/answer/7391672)
4. Tap **Open**. Choose **Create ROM library** in the guide and pick a writable parent folder, such as **Documents**. Select **Use this folder**, then **Allow**. RetrOS creates its ROM library and the system folders beneath it.
5. If your games are already on a USB drive or in another folder, use **Choose game folder** or **Settings → Folders → Add folder**. Choose **Use in place** to play from that storage, or **Import to device** to make a local copy.

If Android reports an incompatible device or an installation restriction, read the message before proceeding. Some managed devices restrict installation to their approved app stores. Individual emulator cores also have their own hardware and firmware requirements. [Core and BIOS guide](native-install-files.md)

## 2. Install the Windows companion

1. On the Windows PC, click **RetrOS Companion setup** above. When the download finishes, open File Explorer, choose **Downloads**, then double-click **RetrOS-Companion-Setup-x64.exe**.
2. This preview has an unsigned installer. If Windows says **Windows protected your PC**, select **More info** to see the filename and publisher. Check the filename against the official release and, if you wish, compare its checksum using the steps below. On your own PC, select **Run anyway** if you trust the file and want to install it. A managed PC may require your administrator. [Official release and checksums](https://github.com/copperfieldmedia/RetrOS/releases/latest)
3. Follow the setup wizard. The default location installs for your Windows account. You can choose a desktop shortcut. Click **Install**, leave **Open RetrOS Companion** ticked, and click **Finish**. The app includes .NET.
4. To open it again, press the Windows key, type **RetrOS Companion**, then press Enter. The first-time guide opens on a new setup. Press **F1** or select **Help** to return to it later.

## 3. Pair the devices

1. Connect the Android device and PC to the same home network. A PC connected by Ethernet to the same router also works. Keep RetrOS open on Android.
2. On Android, open **Settings → Transfers**. If prompted, choose the ROM library as the receiving folder and grant access. Select **Start receiving**.
3. In the companion, select **Find consoles** and choose your device. In a narrow window, open the **Connection** tab to find these controls.
4. Check that the identity shown on Windows matches the one on Android. Tick **Identity matches Android**, enter the six-digit code from the device and select **Pair this computer**. If the code expires, select **New pairing code** on Android.
5. If discovery finds nothing, open **Connect by IP address** in the companion and enter the address shown in Android’s Transfers screen. Check for guest Wi-Fi isolation or a VPN if it still fails.

## 4. Send a game

1. Start with a game file you own or an open-source homebrew game. In the companion, drop the file onto its system in **Folders**. For a whole system, drop the system folder onto its matching destination. Keep multi-file discs together.
2. Open the transfer queue, review the destination, then select **Send missing**. The companion checks the device’s inventory, skips existing paths and shows progress for the rest.
3. After the scan, open **Library** on Android. Select the game and **Play game**. If it is missing, open **Settings → Folders → Scan library**. For a missing BIOS or unavailable emulator, check **Settings → Emulation**.

To add cover art or achievements later, open **Settings → Accounts**. The offline guide links to the official registration pages and explains which fields each provider needs. [Accounts and first-time setup](user-guide.md#accounts)

## Update or uninstall

- **Update Android.** Download the new APK on the same device, open it and choose **Update**. Android requires the same signing identity for an in-place update. If a different installation conflicts, export your saves and artwork from **Settings → Backups** before considering removal.
- **Update Windows.** Let transfers finish and exit the companion, including its tray window. Download and run the latest setup. It reuses the previous installation location and keeps pairing and setup preferences.
- **Remove the companion.** Open **Settings → Apps → Installed apps** on Windows 11, or **Apps & features** on Windows 10. Find **RetrOS Companion** and choose **Uninstall**. To revoke pairing as well, use **Forget paired computer** on Android. The uninstaller preserves your per-user companion settings.
- **Remove Android RetrOS.** Export the saves and media you wish to keep in **Settings → Backups**. Then use Android’s **App info → Uninstall**.

## Check a download on Windows

Open PowerShell in Downloads and run the command for your file. Compare the full SHA-256 value with the line for that filename in the release’s **SHA256SUMS.txt**. [Release checksums](https://github.com/copperfieldmedia/RetrOS/releases/latest/download/SHA256SUMS.txt)

```powershell
Get-FileHash .\RetrOS-Companion-Setup-x64.exe -Algorithm SHA256
Get-FileHash .\RetrOS.apk -Algorithm SHA256
```
