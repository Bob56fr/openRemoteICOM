# Third-party notices

openRemoteTRXLan is licensed under the GNU AGPL v3 or later (see [LICENSE](LICENSE)). It includes or uses the
following third-party material.

## kappanhang (MIT License)

The obfuscation table for the account name and password of the Icom network protocol (protocol data, in
`android/icomlan/src/main/kotlin/com/rfdiy/openremotetrxlan/icomlan/Masquage.kt`) comes from kappanhang
(<https://github.com/nonoo/kappanhang>). No other code from kappanhang, wfview or any other project is copied or
translated: the protocol is implemented from our own description, `docs/protocole-icom-lan.md`.

```
MIT License

Copyright (c) 2020 Norbert Varga HA2NON, Akos Marton ES1AKOS

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Libraries (Apache License 2.0)

Used as compiled dependencies, under the Apache License, Version 2.0
(<https://www.apache.org/licenses/LICENSE-2.0>):

- AndroidX (Core KTX, Activity Compose, Lifecycle) and Jetpack Compose (UI, Material 3) — Google / The Android Open
  Source Project
- kotlinx.serialization — JetBrains
- ZXing core and ZXing Android Embedded (QR code reading) — ZXing authors, JourneyApps
- Kotlin standard library — JetBrains

## Google Play version only

- Google Play In-App Updates library (`com.google.android.play:app-update`), under the Play Core Software Development
  Kit Terms of Service (<https://developer.android.com/guide/playcore#license>). It is only in the `play` build
  type, not in the `debug` and `release` builds.

## Data downloaded at run time

- `cty.dat` country file by AD1C (<https://www.country-files.com>), downloaded by the app for DX Cluster spots.
