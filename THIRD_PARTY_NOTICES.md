# Third-party notices

This project is licensed under the GNU General Public License v3.0; see [LICENSE](LICENSE).

## Miuix

- Project: <https://github.com/compose-miuix-ui/miuix>
- Organization: compose-miuix-ui
- Maintainer: YuKongA
- License: Apache License 2.0 (<https://www.apache.org/licenses/LICENSE-2.0>)

## Material Components for Android

- Project: <https://github.com/material-components/material-components-android>
- Organization: Google / material-components
- License: Apache License 2.0 (<https://www.apache.org/licenses/LICENSE-2.0>)

## blur-engine

- Project: <https://github.com/MrSluffy/blur-engine>
- Author: MrSluffy
- License: Apache License 2.0 (<https://www.apache.org/licenses/LICENSE-2.0>)

## WeChat-LiquidGlass

- Project: <https://github.com/liuran001/WeChat-LiquidGlass>
- Copyright (c) 2026 liuran001
- License: MIT

The bottom navigation bar under `app/src/main/java/com/wechatglass/liquidtab/`
is ported and adapted from WeChat-LiquidGlass. The port keeps the original
MIT copyright notice in each source file and changes only:

- package name (`com.wechatglass.liquidtab`);
- the libxposed API 102 hook bridge, replaced with the module's legacy
  Xposed API 82 bridge;
- the host table, limited to WeChat (`com.tencent.mm`);
- software-canvas guards so WeChat's own `BlurView` cannot crash the
  RuntimeShader path.

```text
MIT License

Copyright (c) 2026 liuran001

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

## AndroidLiquidGlass / Backdrop

- Project: <https://github.com/Kyant0/AndroidLiquidGlass>
- Author: Kyant (<https://github.com/Kyant0>)
- License: Apache License 2.0

The settings app's liquid-glass bottom navigation uses the `backdrop` 2.0.2
Android artifact and adapts the project's `LiquidBottomTabs` example. The
adapted Kotlin files under `app/src/main/java/com/wechatglass/liquidnav/`
keep the Apache-2.0 attribution header. The full license is available at
<https://www.apache.org/licenses/LICENSE-2.0>.

## WeKit

- Project (maintained): <https://github.com/Ujhhgtg/WeKit>
- Upstream: <https://github.com/cwuom/WeKit>
- Authors / Organizations: Ujhhgtg; cwuom
- License: GNU General Public License v3.0 (see [LICENSE](LICENSE))

WeKit is acknowledged with thanks as a reference implementation for the
message data layer, real-time message monitoring, native message send/delete
paths, and the anti-revoke approach. The module's anti-revoke feature keeps
the original message data in its own SQLite table and uses an independent red
「（已撤回）」 label outside the message bubble.
