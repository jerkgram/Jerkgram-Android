# Third-party notices and source locations

Telegram-derived files retain their original GPL-2.0-or-later notices and the root
[LICENSE](LICENSE). This is not a blanket relicensing of third-party code.
tinyasr includes GPL v3; its license text is also in [LICENSES/GPL-3.0.txt](LICENSES/GPL-3.0.txt).
Combined distributions must respect the applicable terms.

## Winter

The [Winter module](docs/WINTER.md) uses Jerkgram Winter 217 r3 assets and
particle behavior adapted from Swiftgram SGNY revision
`04e310c425b89525d6b21afd64ce3045c21fb98e`. Original source acknowledgments
are preserved in the renderer and module documentation.

## Pinned source dependencies

The commit recorded in the Git tree is authoritative. Initialize recursively.
License texts below are supplied by each dependency at that exact revision.
Nested dependencies have their own notices and submodule/lockfile pins.

| Source path | Repository | Revision | License / notice files at source |
| --- | --- | --- | --- |
| `TMessagesProj/jni/td` | [td](https://github.com/tdlib/td) | `022d60202e446ad1287b9fb68e687c8a0760788b` | [LICENSE_1_0.txt](https://github.com/tdlib/td/blob/022d60202e446ad1287b9fb68e687c8a0760788b/LICENSE_1_0.txt) |
| `TMessagesProj/jni/tgcalls` | [tgcalls](https://github.com/TelegramMessenger/tgcalls) | `acbf59f0b6108af3afff0d64c7125ac25a27884a` | [LICENSE](https://github.com/TelegramMessenger/tgcalls/blob/acbf59f0b6108af3afff0d64c7125ac25a27884a/LICENSE) |
| `TMessagesProj/jni/third_party/absl` | [abseil-cpp](https://github.com/abseil/abseil-cpp) | `d9b93ccc244c39cb02fc9a3413dbeeed0ac95e70` | [LICENSE](https://github.com/abseil/abseil-cpp/blob/d9b93ccc244c39cb02fc9a3413dbeeed0ac95e70/LICENSE) |
| `TMessagesProj/jni/third_party/boost-regex` | [regex](https://github.com/boostorg/regex) | `4cbcd3078e6ae10d05124379623a1bf03fcb9350` | See source headers / package metadata; no top-level license file inventoried. |
| `TMessagesProj/jni/third_party/boringssl` | [boringssl](https://github.com/google/boringssl) | `2b44a3701a4788e1ef866ddc7f143060a3d196c9` | [LICENSE](https://github.com/google/boringssl/blob/2b44a3701a4788e1ef866ddc7f143060a3d196c9/LICENSE) |
| `TMessagesProj/jni/third_party/dav1d` | [dav1d](https://github.com/videolan/dav1d) | `6c7bee685677fd997a431302be4fea8ea4017606` | [COPYING](https://github.com/videolan/dav1d/blob/6c7bee685677fd997a431302be4fea8ea4017606/COPYING) |
| `TMessagesProj/jni/third_party/ffmpeg` | [FFmpeg](https://github.com/FFmpeg/FFmpeg) | `8dca1586f468bfcbb78ae3ed618af1361d9f140a` | [COPYING.GPLv2](https://github.com/FFmpeg/FFmpeg/blob/8dca1586f468bfcbb78ae3ed618af1361d9f140a/COPYING.GPLv2), [COPYING.GPLv3](https://github.com/FFmpeg/FFmpeg/blob/8dca1586f468bfcbb78ae3ed618af1361d9f140a/COPYING.GPLv3), [COPYING.LGPLv2.1](https://github.com/FFmpeg/FFmpeg/blob/8dca1586f468bfcbb78ae3ed618af1361d9f140a/COPYING.LGPLv2.1), [COPYING.LGPLv3](https://github.com/FFmpeg/FFmpeg/blob/8dca1586f468bfcbb78ae3ed618af1361d9f140a/COPYING.LGPLv3), [LICENSE.md](https://github.com/FFmpeg/FFmpeg/blob/8dca1586f468bfcbb78ae3ed618af1361d9f140a/LICENSE.md) |
| `TMessagesProj/jni/third_party/libprisma` | [libprisma](https://github.com/TelegramMessenger/libprisma) | `94640c63c20eacdf70e37e23198d9ab53c802ebd` | [LICENSE](https://github.com/TelegramMessenger/libprisma/blob/94640c63c20eacdf70e37e23198d9ab53c802ebd/LICENSE) |
| `TMessagesProj/jni/third_party/libsrtp` | [libsrtp](https://chromium.googlesource.com/chromium/deps/libsrtp) | `cd5d177bf1fde755ddb4c7f0d9ff7693f8b49e5e` | LICENSE |
| `TMessagesProj/jni/third_party/libvpx` | [libvpx](https://github.com/webmproject/libvpx) | `6df3ec34557879fff673706f4a1d9fbd0f3a6f0e` | [LICENSE](https://github.com/webmproject/libvpx/blob/6df3ec34557879fff673706f4a1d9fbd0f3a6f0e/LICENSE) |
| `TMessagesProj/jni/third_party/libyuv` | [libyuv](https://chromium.googlesource.com/libyuv/libyuv) | `1e2e3a35993609da1d89ac170b907719d555f4b3` | LICENSE |
| `TMessagesProj/jni/third_party/openh264` | [openh264](https://github.com/cisco/openh264) | `1bca62311e447fd9c39fc93de2c4b96cd5ce971c` | [LICENSE](https://github.com/cisco/openh264/blob/1bca62311e447fd9c39fc93de2c4b96cd5ce971c/LICENSE) |
| `TMessagesProj/jni/third_party/sframe` | [sframe](https://github.com/cisco/sframe) | `6a37f061f4eda0c6594c91ecf99b5ff498c8c124` | [LICENSE](https://github.com/cisco/sframe/blob/6a37f061f4eda0c6594c91ecf99b5ff498c8c124/LICENSE) |
| `TMessagesProj/jni/third_party/sqlite` | [sqlite](https://github.com/sqlite/sqlite) | `57520227c95396ce39ba6ecaac8d475b78dd3964` | [LICENSE.md](https://github.com/sqlite/sqlite/blob/57520227c95396ce39ba6ecaac8d475b78dd3964/LICENSE.md) |
| `TMessagesProj/jni/tinyasr` | [tinyasr](https://github.com/dkaraush/tinyasr) | `5ac356bb1e46c1898ae0941f84337c777f76a1a9` | [LICENSE](https://github.com/dkaraush/tinyasr/blob/5ac356bb1e46c1898ae0941f84337c777f76a1a9/LICENSE) |
| `TMessagesProj/jni/tinylid` | [tinylid](https://github.com/dkaraush/tinylid) | `dc720ee2289ff0cbf5959a888294be1b928ac072` | See source headers / package metadata; no top-level license file inventoried. |
| `TMessagesProj/jni/twidget/nova` | [nova-safe](https://github.com/TelegramMessenger/nova-safe) | `a0d05eaabffd719627c9e7304604d60af04acb32` | [LICENSE.md](https://github.com/TelegramMessenger/nova-safe/blob/a0d05eaabffd719627c9e7304604d60af04acb32/LICENSE.md) |
| `TMessagesProj/jni/twidget/twidget` | [twidget](https://github.com/TelegramMessenger/twidget) | `21f54c13d1764ffacfdb7c528603c73d16cf43af` | [LICENSE](https://github.com/TelegramMessenger/twidget/blob/21f54c13d1764ffacfdb7c528603c73d16cf43af/LICENSE), [THIRD_PARTY_NOTICES.md](https://github.com/TelegramMessenger/twidget/blob/21f54c13d1764ffacfdb7c528603c73d16cf43af/THIRD_PARTY_NOTICES.md) |
| `TMessagesProj/jni/twidget/widget-sandbox` | [widget-sandbox](https://github.com/TelegramMessenger/widget-sandbox) | `8cc07581e844581059269dac79a04144f729117c` | [THIRD_PARTY_NOTICES.md](https://github.com/TelegramMessenger/widget-sandbox/blob/8cc07581e844581059269dac79a04144f729117c/THIRD_PARTY_NOTICES.md) |
| `TMessagesProj/jni/voip/webrtc` | [webrtc](https://github.com/ali-fareed/webrtc) | `f52456fd658c01de0551d23a44ebfffe0f35c128` | [LICENSE](https://github.com/ali-fareed/webrtc/blob/f52456fd658c01de0551d23a44ebfffe0f35c128/LICENSE), [license_template.txt](https://github.com/ali-fareed/webrtc/blob/f52456fd658c01de0551d23a44ebfffe0f35c128/license_template.txt) |
| `TMessagesProj/jni/wallet-engine` | [wallet-engine](https://github.com/dkaraush/wallet-engine) | `5c65e47cb8d68727c20d89382d0bc51292486b9a` | [LICENSE-APACHE](https://github.com/dkaraush/wallet-engine/blob/5c65e47cb8d68727c20d89382d0bc51292486b9a/LICENSE-APACHE), [LICENSE-MIT](https://github.com/dkaraush/wallet-engine/blob/5c65e47cb8d68727c20d89382d0bc51292486b9a/LICENSE-MIT) |
| `TMessagesProj_Modules/jlatexmath` | [jlatexmath-android](https://github.com/dkaraush/jlatexmath-android) | `7f5bf74af829081093b01155dbdd85acd2ee7c90` | [COPYING](https://github.com/dkaraush/jlatexmath-android/blob/7f5bf74af829081093b01155dbdd85acd2ee7c90/COPYING), [LICENSE](https://github.com/dkaraush/jlatexmath-android/blob/7f5bf74af829081093b01155dbdd85acd2ee7c90/LICENSE) |
| `TMessagesProj_Modules/media` | [media](https://github.com/Arseny271/media) | `393837e1b6f2591d0fa943c176fefeb5952955ad` | [LICENSE](https://github.com/Arseny271/media/blob/393837e1b6f2591d0fa943c176fefeb5952955ad/LICENSE) |

## Vendored source and SDKs

Vendored Xiph Ogg/Opus/Opusfile, Breakpad, PFFFT, Lottie, libevent, JNI Zero,
and the legacy JLatexMath tree retain their license/copyright files and source
headers in `TMessagesProj/jni/` and `TMessagesProj/lib/`. Font licensing notices
are kept in packaged assets. Do not strip these notices from redistributions.

Gradle dependencies are declared with versions in the root and module build
files. Included builds provide Media3, JLatexMath and WebRTC. Other dependencies
include AndroidX (Apache 2.0), Markwon (Apache 2.0), Vosk (Apache 2.0), Guava
(Apache 2.0), Gson (Apache 2.0), ZXing (Apache 2.0) and their transitive packages.
Consult each resolved artifact's POM, LICENSE and NOTICE before redistribution;
this inventory is not a claim that a complete transitive resolution was run.

Google Play Services, Firebase, ML Kit, Play Integrity, reCAPTCHA, Google billing
and Huawei SDKs are external vendor dependencies and retain their respective
licenses/terms. Their service credentials are not included. The tracked
`TMessagesProj/libs/libgsaverification-client.aar` is an upstream vendor binary,
not Jerkgram source; its use is subject to the vendor terms. No claim is made
that proprietary vendor SDK source is included.

## Binary/source inventory

[docs/prebuilt-artifacts.json](docs/prebuilt-artifacts.json) records hashes of
bundled native archives, the vendor AAR and Gradle wrapper. Native rebuild
recipes and pinned source are supplied; see [BUILDING.md](BUILDING.md). These
hashes do not certify that rebuilding will be byte-identical.

Some dependency repositories do not provide a top-level license file. Retain
their existing headers/notices, and resolve licensing for the intended binary
distribution with those upstream maintainers before claiming a complete licensing
clearance. This source publication is not such a clearance.
