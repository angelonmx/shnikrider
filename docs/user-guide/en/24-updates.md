## Updates, Shizuku and root {#updates}

Shnikrider updates itself from the Shnikrider releases on GitHub. The settings for updates are in **Updates and installation**.

Some features need permissions that Android grants only through adb, the Android Debug Bridge. Shnikrider can get them through Shizuku, or through root on a rooted device. The setting for root is in **Shizuku and root**.

### Stable releases and development builds {#updates-channels}

Shnikrider is published in two kinds of builds:

- Stable releases, named by version, such as Shnikrider 0.6.0. They are on the [Shnikrider releases page](https://github.com/aaron-gh/SandFly/releases).
- Development builds, built from each change to Shnikrider. They get changes sooner than stable releases, and are tested less.

Each build has a build number, which goes up with each change. **Updates and installation** > **Check for updates** shows the version and build number of the installed Shnikrider, such as "Version 0.6.1, build 1234".

By default, Shnikrider offers only stable releases. To get development builds too, turn on **Updates and installation** > **Development builds**. Shnikrider then offers whichever build is newer, a development build or a stable release, and checks for updates about once an hour instead of once a day.

### Check for updates {#updates-check}

1. Go to **Updates and installation**.
2. Choose **Check for updates**.

Shnikrider shows "Checking for updates", then one of these:

- "Shnikrider is up to date".
- A dialog **Shnikrider build** *number* **is available**, with the changes in the new build. For a stable release, the changes are the release notes. For a development build, they are the changes since the installed build. Choose **Install** to install it, or **Cancel**.
- "Could not check for updates", when GitHub can't be reached. Try again later.

### Automatic update checks {#updates-automatic}

**Updates and installation** > **Automatically check for updates** is on by default. While Shnikrider is on, it checks for a new build 30 seconds after it starts and then once a day, or once an hour with **Development builds** on. When a new build is available, Shnikrider shows the notification **Shnikrider update available**, with the changes. Each build is announced once.

The notification needs permission for Shnikrider to show notifications. If notifications are off for Shnikrider, the build is announced when they are turned on.

Turn off **Automatically check for updates** to check only with **Check for updates**.

### Install an update {#updates-install}

1. Tap the **Shnikrider update available** notification, or choose **Install** in the dialog of **Check for updates**.
2. The first time, Android opens the setting that allows Shnikrider to install apps, and Shnikrider shows "Allow Shnikrider to install apps, then try the update again". Turn on the setting, go back, and repeat step 1.
3. Shnikrider shows "Downloading update" and the progress of the download in a notification.
4. When the download is complete, the Android install prompt opens. Choose **Update** or **Install**.

Shnikrider restarts with the new build, with the same settings. If the install prompt doesn't open, such as when the screen turned off during the download, tap the notification **Shnikrider update downloaded**. The notification goes away after 10 minutes.

Shnikrider installs only builds of Shnikrider signed with the Shnikrider key. If the download is something else, Shnikrider shows "The download is not a build of this app, so it was not installed". If the download fails after several attempts, Shnikrider shows "Could not download the update".

A build of Shnikrider that you build yourself is signed with another key. Android doesn't install a Shnikrider release over it, or the other way around. Uninstall one before you install the other.

On a watch, see [](#devices-watch-updates).

### Appear installed from Google Play {#updates-play-installer}

Some apps, such as some banking apps, turn off accessibility services that Android records as installed from anywhere other than Google Play. **Updates and installation** > **Appear installed from Google Play** makes Android record Google Play as the installer of Shnikrider, so that those apps keep Shnikrider on. The setting is off by default and needs Shizuku or root.

When you turn on the setting, Shnikrider installs its own APK again through Shizuku, naming Google Play as the installer. Shnikrider restarts during the install, so speech stops for a moment. The app and its settings stay the same. Only what other apps are told about the installer changes. An app can still find out in other ways that Shnikrider wasn't installed from Google Play.

While the setting is on:

- Shnikrider installs updates through Shizuku, so that Google Play stays the recorded installer. If that fails, Shnikrider installs the update with the Android install prompt.
- If something records another installer, such as an update installed while Shizuku wasn't running, Shnikrider records Google Play again the next time Shizuku allows Shnikrider. Until then, the setting shows "On, but Google Play isn't recorded as the installer yet. Shnikrider sets it when Shizuku is available."

Turning the setting off records the installer that Shnikrider had before.

Without Shizuku, the setting can't change the installer. Its **Copy command** action copies an adb command that does the same from a computer, in the folder that has `sandfly.apk`:

```
adb install -r -i com.android.vending sandfly.apk
```

To record the installer as a normal install again, run `adb install -r sandfly.apk`.

### Shizuku {#updates-shizuku}

[Shizuku](https://shizuku.rikka.app) is an app that runs commands for other apps with the permissions of adb. With Shizuku running and allowing Shnikrider, Shnikrider grants itself permissions that Android gives only through adb, and runs commands that only adb can run. Shnikrider needs Shizuku version 11 or later.

#### Set up Shizuku {#updates-shizuku-setup}

1. Install Shizuku and start it, as the Shizuku app describes. On Android 11 and later, Shizuku can start with wireless debugging, without a computer. On a rooted device, Shizuku can also start with root.
2. Turn on Shnikrider, or turn it off and on again if it is on.
3. When Shnikrider starts with Shizuku running, Shizuku asks whether to allow Shnikrider. Choose to allow it.

Shnikrider asks Shizuku only once by itself. After that, a feature that needs Shizuku asks when you turn it on. If you chose to deny Shnikrider and not ask again, allow Shnikrider in the Shizuku app.

Shizuku started with wireless debugging or adb stops when the device restarts. Start it again in the Shizuku app.

#### Features that use Shizuku or root {#updates-shizuku-features}

Without Shizuku or root, these features are unavailable or work in a limited way, as described in their chapters:

- **Touch** > **Fix stuck touch exploration**, on by default, needs the DUMP permission to fix touch exploration when Android leaves a touch down. Without it, Shnikrider says only that touch exploration may be stuck. See [](#touch).
- **Audio output** > **Speaker when away from your ear** needs permission to manage calls. Requires Android 12 or later. See [](#sound).
- **Audio output** > **Reset accessibility audio after calls** works only through Shizuku or root. Requires Android 13 or later. See [](#sound).
- **Volume keys** > **Volume key shortcuts with the screen off** works only through Shizuku, not root. See [](#buttons).
- **Overview** > **Use Shnikrider's overview** reads and opens the recent apps through Shizuku or root. Without them, the overview of the system opens instead. Alt+Tab, opening apps in split screen, and the **Older app** and **Newer app** commands also need Shizuku or root. See [](#display).
- The switches of the Shnikrider quick settings panel, such as Wi-Fi, Bluetooth, mobile data and airplane mode, and its brightness, auto-rotate, night light, extra dim, color and display size controls. Without Shizuku or root, some switches open the settings of the system instead. See [](#display).
- The clipboard history adds text copied in other apps only through Shizuku or root, with **Add copies from other apps** in the history. See [](#typing).
- Gboard plays its own key feedback, such as **Vibrate on keypress**, while you explore its keys only through Shizuku or root. See [](#typing).
- Commands that run the accessibility shortcut of another accessibility service. See [](#commands).
- Scripts and macros that press keys, or type text where there is no text field, and macro steps that change the quick settings controls listed above. See [](#scripts) and [](#macros).
- **Updates and installation** > **Appear installed from Google Play**. See [](#updates-play-installer).

When Shnikrider starts with Shizuku or root allowed, it grants itself the permissions that the features you have turned on need.

#### Grant permissions with adb {#updates-adb}

Without Shizuku, a setting that needs an adb permission shows the adb command in its description, and its **Copy command** action copies the command to the clipboard. Run the command from a computer with adb, with the device connected and USB debugging or wireless debugging on, then go back to the setting.

The commands are:

- For **Fix stuck touch exploration**:

  ```
  adb shell pm grant io.github.aaron_gh.sandfly android.permission.DUMP
  ```

- For **Speaker when away from your ear**:

  ```
  adb shell appops set io.github.aaron_gh.sandfly MANAGE_ONGOING_CALLS allow
  ```

- For moving accessibility shortcuts from Backtalk Aaron. See [](#getting-started-backtalk).

  ```
  adb shell pm grant io.github.aaron_gh.sandfly android.permission.WRITE_SECURE_SETTINGS
  ```

**Reset accessibility audio after calls** has no permission that adb can grant. Without Shizuku, the setting shows an adb command that resets the accessibility audio output once, for when speech plays on the earpiece after a call. The command names the installed APK, so copy it again after Shnikrider updates.

### Use root instead of Shizuku {#updates-root}

On a rooted device, Shnikrider can run its commands with root instead of Shizuku. Turn on **Shizuku and root** > **Use root instead of Shizuku**. The setting is off by default.

Shnikrider then runs the commands through `su`, as the shell user, the user that adb and Shizuku use. The root manager of the device, such as Magisk or KernelSU, asks whether to grant root to Shnikrider. Features that need Shizuku use root while the setting is on, except **Volume key shortcuts with the screen off**, which isn't shown in root mode. When `su` doesn't grant root, the overview and split screen say "No root access".

Note: If `su` on the device can't run commands as the shell user, Shnikrider runs them as root. Adding copies from other apps to the clipboard history and the hotspot switch don't work then.
