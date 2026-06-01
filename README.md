# 倒班提醒

原生 Android 倒班提醒应用，支持白班、夜班、行政班的循环排班、单日调整、提前 12 小时提醒，以及从通知中跳转系统闹钟设置。

## 默认班次

- 白班：08:30-20:30
- 夜班：20:30-次日 08:30
- 行政班：08:30-17:30

## 构建

```powershell
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```

APK 输出：

- Debug：`app/build/outputs/apk/debug/app-debug.apk`
- Release：`app/build/outputs/apk/release/app-release.apk`

Release 包使用项目本地 keystore 签名。请保存好 `release-key.jks` 和 `keystore.properties`，以后升级同一应用需要继续使用它们。
