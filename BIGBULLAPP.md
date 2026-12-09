# BigBullApp

BigBullApp, CloudStream tabanlı Android uygulamasının **BigBullApp** repositorisi önceden eklenmiş sürümüdür.

## Built-in extension repository

CloudStream repository manifest:

```text
https://raw.githubusercontent.com/F0Rextasy/bigbullapp-cs/master/repo.json
```

Plugin list used by that repository:

```text
https://raw.githubusercontent.com/F0Rextasy/bigbullapp-cs/builds/plugins.json
```

The repository is exposed through `RepositoryManager.PREBUILT_REPOSITORIES`. Download plugins from the BigBullApp repository in the app's Extensions screen. Only use extensions and sources that comply with copyright and applicable law.

## Build

Requirements: JDK 17, Android SDK (compile SDK 37), and network access for Gradle dependencies.

```sh
./gradlew :app:assembleStableDebug
```

APK output:

```text
app/build/outputs/apk/stable/debug/app-stable-debug.apk
```

## Source changes

- `app/src/main/java/com/lagradost/cloudstream3/plugins/RepositoryManager.kt`
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/values-b+tr/strings.xml`
- `app/src/debug/res/values/strings.xml`

The upstream CloudStream license and attribution are retained.
