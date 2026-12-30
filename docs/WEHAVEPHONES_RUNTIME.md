# WeHavePhones runtime (Battle.net + retail WoW)

The app runs the official Battle.net client and the installed ARM64 retail World
of Warcraft client in one Wine container on one runtime, with no switch between
them. It bundles a single runtime profile, `p10-ge34`. This document describes
that profile, the patched Wine `ntdll` and `wineserver` it depends on and how
they are built. How the app applies a profile is described in
[WEHAVEPHONES_APP.md](WEHAVEPHONES_APP.md).

## The runtime

The container runs `proton-10.0-34-arm64ec` (GE-Proton 10.0-34) for both
applications. The layer's `ntdll` pair is replaced with a build whose ARM64
syscall stubs are self-contained (the dispatcher pointer is read from
TEB+0x308) and that waits a 100 ms grace in `RtlExitUserThread`. With it
Battle.net renders its signed-in home page, and Play launches `Wow-ARM64.exe`,
which reaches the rendered login screen under the same runtime.

Stock Proton 10 renders Battle.net's Chromium (CEF) UI, but the retail client
stalls after `Dx11/D3d12 Device Create Successful`. The Proton 11 builds that
were tried (GE 11.0-5, 11.0-7.1 and 11.0-7.2, and Proton-CachyOS 11.0) did not
render Battle.net's CEF browser at all, whatever Chromium flags were used: the
renderer's Mojo connection to the browser timed out. The app therefore ships
Proton 10.

## Profile `p10-ge34`

The profile is
`app/src/wehavephones/assets/wehavephones/wehavephones-runtime-profiles.json`:

| Setting | Value |
| --- | --- |
| `wineVersion` | `proton-10.0-34-arm64ec` |
| Battle.net flags (`bnet.bat`) | `--disable-gpu --enable-features=NetworkServiceInProcess2 --js-flags=--no-opt` |
| Environment | `FEX_MULTIBLOCK=1`, `MESA_SHADER_CACHE_DISABLE=false`, `WINE_FDSAN_LEVEL=off`, `WINE_ESYNC_RECYCLE=` the WoW executables (see [Event reuse](#event-reuse-in-ntdll)) |
| Graphics driver | `turnip26.3.0-devel-1b51639c20` |

Artifacts it installs:

| Artifact | Target | sha256 |
| --- | --- | --- |
| layer `GE-proton-10.0-34-arm64ec.wcp` | `files/imagefs/opt/proton-10.0-34-arm64ec` | `50344ec9…` |
| `ntdll-grace-copysafe-10.0-34.dll` | `opt/proton-10.0-34-arm64ec/lib/wine/aarch64-windows/ntdll.dll` and prefix `drive_c/windows/system32/ntdll.dll` | `0bfb2457…` |
| `ntdll-grace-copysafe-reuse-10.0-34.so` | `opt/proton-10.0-34-arm64ec/lib/wine/aarch64-unix/ntdll.so` | `3fef7f05…` |
| `arm64-vkd3d.dll`, `arm64-libc++.dll`, `arm64-libunwind.dll` | `C:\arm64-*.dll` in the prefix | `f1c11399…`, `ed9edb58…`, `535c6c86…` |
| `wineserver-android-owner-10.0-34` | `opt/proton-10.0-34-arm64ec/bin/wineserver` | `a2b4a4f0…` |
| `win32u-copydata-textfield-10.0-34.so` | `opt/proton-10.0-34-arm64ec/lib/wine/aarch64-unix/win32u.so` | `32f652d2…` |
| `user32-copydata-10.0-34.dll` | `opt/proton-10.0-34-arm64ec/lib/wine/aarch64-windows/user32.dll` and prefix `drive_c/windows/system32/user32.dll` | `b1508e49…` |

The APK bundles the SHA-256-pinned GE-Proton 10.0-34 layer. First-run setup
installs it offline, then `WeHavePhonesRuntimeApplier` copies the patched
`ntdll` pair over the stock one in the layer and in the prefix (sha256-checked,
with a snapshot and read-back), places the ARM64 DLLs and replaces the layer's
`wineserver`, `win32u.so` and `user32.dll`. Artifacts marked
`"executable": true` are written next to their target, given the execute bit
and renamed into place, so a process that is still running keeps its old file. The three ARM64 DLLs
are copied into `system32` again when `bnet.bat` and `wow.bat` start.
`scripts/install-wine-layer-adb.py` installs a verified `.wcp` layer onto a
phone from a computer, for manual tests.

### Graphics default

The graphics setup is chosen per device by the [device rules](DEVICE_PROFILES.md). The rules
bundled with the app reproduce the earlier driver defaults for the phones that were tested. WoW
runs in D3D11 through DXVK instead of D3D12 on Adreno 7xx since rules v8 and on every other GPU
since rules v9.

Adreno 6xx and 7xx (and an unknown GPU) use **Mesa Turnip 26.3.0-devel (git-1b51639c20)**.
Since rules v14 they first try the driver ID `turnip26.3.0-devel-1b51639c20-pvtmem`, then the
unpatched `turnip26.3.0-devel-1b51639c20`, which players can also pick on the Play screen. The
unpatched build is WinNative's WN-Turnip 1.17 "Balanced" release, the exact binary tested with
Classic Era on a Galaxy S23+. The
[driver manifest](../app/src/wehavephones/assets/wehavephones/graphics/turnip.json)
pins both the archive and library SHA-256. The build helper and runtime checks
verify the archive before packaging.

The `-pvtmem` build is the same recipe plus
[`turnip-pvtmem-min.patch`](../patches/mesa/turnip-pvtmem-min.patch), and
`scripts/build-turnip-pvtmem-docker.sh` reproduces it byte for byte
([manifest](../app/src/wehavephones/assets/wehavephones/graphics/turnip-pvtmem.json)). Turnip
keeps every shader private memory (`pvtmem`) buffer it has outgrown, because older shaders still
point at it. The patch lets `TU_PVTMEM_MIN_FIBER` set the size of the first buffer, and the
profiles that list this driver set it to 4608 bytes per fiber, what WoW Forever needs on an
Adreno 740. In Forever on the Galaxy S23+ this kept one 108 MiB buffer instead of five buffers of
372 MiB in total, and the game held about 100 MiB less GPU memory. The unpatched build ignores the
variable. Adreno 800-839 phones try Turnip V32-RP6sched and
**Gen 8 Turnip**
([manifest](../app/src/wehavephones/assets/wehavephones/graphics/turnip-gen8-stevenmxz-v37.json))
first. If a driver fails its test load, the next one in the profile (finally the system driver) is
used. Adreno 840 phones use the system driver, because every Turnip build drew glitches in WoW on a
OnePlus 15. Non-Adreno devices
retain the wrapper's system Vulkan path with the BCn compat layer.
The BCn layer is built from source by `scripts/build-bcn-layer.sh` and ships in `layers.tzst`,
which the app extracts after `extra_libs.tzst` so it replaces the older binary that archive carries.
Our patch frees each decode's descriptor set and image view when its command buffer is reset or
freed. The older layer never freed them, so WoW's memory grew until it froze on the Pixel 8a.

The rules replace the graphics `version` of the container at session start. The `p10-ge34` profile
still sets that `version` so Play keeps existing managed containers consistent through the usual
snapshot and read-back verification, but it no longer decides the driver. Other graphics settings
and the Wine descriptor workaround is retained. The old 26.0 archive remains
available for an explicit rollback trial.

## Behavior notes

- **Battle.net flags.** CEF 108's separate network utility process crashed
  during a fresh-container check. Running it in the client process
  (`--enable-features=NetworkServiceInProcess2`) allowed sign-in and the game
  install confirmation to render. The feature name comes from
  [Chromium 108's feature definition](https://chromium.googlesource.com/chromium/src/+/refs/tags/108.0.5359.125/content/public/common/content_features.cc).
  `--js-flags=--no-opt` turns off V8's optimizing compiler. Battle.net's client
  and browser are 32-bit x86 code under FEX, so V8's optimized x86 code would be
  translated a second time. Without it the S23 painted Battle.net's Play button
  about 3.6 s sooner (5 against 5 starts, November 2026).
- **FEX.** The profile turns multiblock on (`FEX_MULTIBLOCK=1`). Container
  values win over every preset, so the Stability shortcuts get it too. On the S23
  Battle.net signed in about 4 s sooner and painted Play about 7 s sooner with it
  (5 against 5 starts, November 2026). WoW is native ARM64 and does not use FEX.
  The freezes before and during sign-in that became more frequent with it came
  from a lost wake-up in `ntdll` (see
  [Separate alerts for 32-bit code](#separate-alerts-for-32-bit-code)).
  The archive's asset ID is `2508`, but both bundled bridges identify as
  `FEX-2601-116-g1268a39` ([source revision](https://github.com/FEX-Emu/FEX/tree/1268a3910cae02ceb1f3854b647a2397a24f7df7)).
  Use that revision when checking supported controls. In particular, code
  modification checks use `FEX_SMCCHECKS` (`mtrack` by default, or `full`),
  rather than `FEX_SMC_CHECKS`. `FEX_PARANOIDTSO` no longer exists in this build.
  The standalone Battle.net and installer shortcuts use the Stability preset:
  scalar, vector and memcpy TSO enabled, half-barrier TSO enabled, reduced x87
  precision disabled. The one-button Play shortcut uses the container's preset.
  Shortcut environment overrides win over container values and preset defaults,
  and apply to the Wine session and its children. They are not isolated to
  Battle.net if a game is subsequently started in the same session.
  An overnight boot screen on the S23+
  found no speed gain from strict split locks. Its screenshot timing varied by
  tens of seconds between starts, too much to show the multiblock gain that
  timing from Battle.net's own log found later. `FEX_SMCCHECKS=full`
  stalled before rendering in all five clean trials. Retain `mtrack` on this
  setup. That screen did not reproduce the baseline's intermittent hang and
  did not include WoW validation.
- **Hidden batch runner.** The 32-bit hidden batch runner (`tools/wcrun`) must
  start native `cmd.exe` through `C:\windows\Sysnative` under WOW64. Otherwise
  the batch's `System32` copies land in `SysWOW64`, leaving ARM64 WoW without
  its VKD3D DLLs. Copying those DLLs into the prefix once is insufficient:
  graphics-wrapper preparation can restore Wine's original D3D12 DLL before the
  next batch runs, so the native batch reapplies the bundled DLLs after that
  preparation.
- **Guest output.** Guest stdout and stderr are drained even when no log file
  can be opened. Secure Folder cannot write the primary user's Downloads path,
  so session logs fall back to the app instance's private
  `files/wehavephones/logs` directory. Without pipe readers, graphics
  diagnostics can fill stderr and block WoW's rendering thread.
  `scripts/test-wehavephones-process.sh` checks both full pipes without a
  logger, observer failure, and selection of the private log directory.
- **Shader cache.** The profile sets `MESA_SHADER_CACHE_DISABLE=false`, so the
  [on-disk shader cache](https://docs.mesa3d.org/envvars.html#mesa-shader-cache-disable)
  stays on and later launches reuse compiled shaders. Earlier profiles disabled it
  to work around a Mesa `compile failed!` abort that Classic Era hit right after
  creating its D3D12 device on an older Turnip. With the cache re-enabled on
  Turnip 26.3, the game launched without that abort on the S23+ on 2026-10-11.
  The value is set explicitly rather than omitted because the applier only
  replaces keys the profile lists, so existing prepared containers would
  otherwise keep the old `true`. Cache files are never deleted.
- **fdsan.** The profile requests `WINE_FDSAN_LEVEL=off`. On Android API 29+ the
  guest launcher preloads `libwehavephones_fdsan.so` before Wine starts when a
  container requests `off` or diagnostic `warn`. This extends the Android 17
  workaround to Android 16, where Classic Era also aborted with
  `fdsan: attempted to close file descriptor ... owned by FILE*`, and loading the
  shim before Wine also covers failures before sign-in. The Android 17 default
  remains available without an explicit profile setting. The setting changes
  only the guest process's sanitizer level, not the Android app or device
  setting. It avoids the fatal check. It does not repair Wine's underlying
  descriptor ownership bug.
- **Battle.net cold starts.** A cold start sometimes stalls in an empty dark
  window and never paints its page. The one-button launcher restarts Battle.net
  in the same session when that happens (see the Play flow in
  [WEHAVEPHONES_APP.md](WEHAVEPHONES_APP.md)).
- **Sign-in.** WeHavePhones reads, types and stores no Battle.net credentials.
  Battle.net signs in with the login it saved itself.
  The Diagnostics screen includes a bounded authentication summary from the
  client's latest main log. It reports page categories, browser states, HTTP
  status and fixed error codes, without URLs, challenge identifiers, account
  details or arbitrary log text. Dev builds also update
  `Download/WeHavePhones/battle-net-auth.txt` during a session so a blank window
  can be investigated without remote ADB. A loaded `Challenge` page does not
  establish that its contents painted or that sign-in succeeded.
- **Wine identifier pattern.** The app only accepts Wine directory names that
  match `WineInfo.pattern` (for example `proton-10.0-34-arm64ec`). Any other name
  makes `XServerDisplayActivity` rewrite `container.wineVersion` to the first
  arm64ec runtime at session start.
- **Shared prefix `ntdll.dll`.** The prefix's `system32/ntdll.dll` is shared by
  every Wine version in the container. The applier writes the patched DLL there
  on every apply, next to the copy in the layer.

### DXVK memory

The app adds three options to `DXVK_CONFIG` at each Play and keeps any others
(`MemoryTransforms.composeEnv`):

- `dxvk.maxChunkSize=16` makes DXVK reserve GPU memory in smaller blocks.
- `d3d11.evictIdleDynamicBuffers=30` turns on the shared memory for upload
  buffers described below. It needs
  [`evict-idle-dynamic-buffers.patch`](../patches/dxvk/evict-idle-dynamic-buffers.patch),
  which is in the bundled aarch64 DXVK 2.3.1. Other DXVK builds ignore it.
- `dxgi.maxFrameLatency=1` lets the CPU prepare one frame ahead of the GPU
  instead of three. Each waiting frame holds its own upload memory. WoW's own
  setting (`GxMaxFrameLatency`) cannot go below 2.

WoW sends geometry to the GPU through 2 MiB dynamic buffers. It fills one,
copies it whole into a second buffer, draws from that, and never frees either.
It uses a different set in each of three frames. A crowd in Orgrimmar on the
Galaxy S23+ took Forever to 307 of them, or 614 MB. GPU memory of the game in
use cannot be swapped out, so Android closed other apps and then the game.

The patch changes three things:

- The second buffer uses the memory of the first instead of a copy of it.
- All of these buffers take their memory from one pool. Once more than 32 hold
  memory, a buffer gives its memory back at the end of the frame, and the next
  frame reuses it. With fewer, that happens after 30 idle frames.
- Pool memory that stays unused goes back to the driver.

A released buffer loses its contents. WoW rewrites these buffers before it uses
them again. If a game ever reads one it has not rewritten, the patch waits 3
frames before it releases any buffer from then on.

In the same walk through the Orgrimmar crowd on the Galaxy S23+, GPU memory
peaked at about 2.0 GB before these changes and at about 1.5 GB after them.

### Observed timings

Measured on a Galaxy S23+ with an earlier host harness:

- Battle.net cold start to rendered signed-in home: 85 to 155 s. The first
  ~60 s can be black or show an empty window even when the start will succeed.
- WoW login screen after Play: ~15 to 30 s. Under memory pressure it can take
  ~75 s or more.
- Battle.net takes `MemAvailable` from ~2.6 GB to ~1.0 to 1.5 GB, with
  `SwapFree` at ~7 to 10 GB.

## The patched ntdll

`patches/wine/arm64-copyable-syscalls-grace-wine10.patch` changes only Wine:

- It makes Wine's ARM64 syscall stubs self-contained, as they are on Windows.
  Each stub loads the syscall dispatcher from TEB+0x308 instead of from an
  `ntdll` data literal, so code that copies the stubs keeps working
  (`include/wine/asm.h`. The dispatcher is initialised in
  `dlls/ntdll/unix/signal_arm64.c`.).
- It adds a 100 ms grace in `RtlExitUserThread` (`dlls/ntdll/thread.c`).

The grace alone was not enough: WoW still stalled with `gx.log` frozen after
device creation while Battle.net rendered. With the self-contained stubs added,
WoW starts and Battle.net still renders.

### How the ntdll was built

- Source: [The412Banner/proton-wine](https://github.com/The412Banner/proton-wine),
  branch `aio-eanet/proton_10.34-GE`, commit
  `c74acb09d51b447f5d5ac56c87608d3ec565a767`, after
  `build-scripts/apply-ge-patches.sh`, plus the patch above.
- Build: `bash build-scripts/build-step-arm64ec.sh --enable-16kb-pages --ntdll`
  (autogen, wine-tools, configure, then only `aarch64-windows/ntdll.dll` and
  `ntdll.so`).
- Configure was run minimally (`--without-x`, `--without-freetype`,
  `--without-fontconfig`, `--without-pulse`, `--without-gstreamer`,
  `--without-vulkan`, `--without-sdl`, `--without-gnutls`, `--without-alsa`,
  `--without-opengl`) because the aarch64 sysroot used for the build also
  contained x86-64 libraries. The GUI drivers come from the GE layer. The host
  `wine-tools` build needed `--without-freetype`, and a stray x86-64
  `libunwind.a` had to be moved out of the way.
- The resulting `ntdll.dll` is pinned by SHA-256 in the runtime profile. The
  `ntdll.so` from this build was later replaced by the one described in
  [Event reuse in ntdll](#event-reuse-in-ntdll), and both files were rebuilt
  for [Separate alerts for 32-bit code](#separate-alerts-for-32-bit-code).

## Separate alerts for 32-bit code

`patches/wine/wow64-native-alert-wine10.patch` changes both `ntdll.dll` and
`ntdll.so`. Battle.net and its browser are 32-bit programs, so each of their
threads runs two copies of `ntdll`, the 32-bit one for the program and the
native one that FEX and Wine use. Both put a waiting thread to sleep with
`NtWaitForAlertByThreadId`, and a thread has only one alert.

FEX takes native locks when it translates code. That can happen after 32-bit
code has queued itself for a lock and before it goes to sleep. If the lock was
released in that moment, the native wait consumed the alert and the 32-bit
code then slept forever, next to a lock that nobody held. Battle.net froze
before its first page or stopped during sign-in. Multiblock made the
translations longer, so it happened more often.

With the patch the native `ntdll` of a 32-bit program marks its waits and
wake-ups with the low bit of the address and the thread ID, and `ntdll.so`
keeps those alerts apart. 64-bit programs such as WoW behave as before.

A 32-bit stress test on the S23+ handed a token between pairs of threads while
other threads made FEX translate the wait code again. All four pairs stopped
within a few hundred hand-offs on the previous `ntdll`. With the patch the same test
made 2.8 million hand-offs in 40 seconds without losing one.

Both files come from the same trees as before with only this patch added. The
`ntdll.dll` is built from the event reuse tree with
`--enable-archs=arm64ec,aarch64` and the target
`dlls/ntdll/aarch64-windows/ntdll.dll`. Without the patch that build has the
same code as the earlier `ntdll.dll`, and the `ntdll.so` is identical.

## Event reuse in ntdll

`patches/wine/esync-event-reuse-wine10.patch` changes only the unix side of
`ntdll` (`ntdll.so`). Under esync, creating an event costs a `wineserver`
call, an `eventfd` and a file descriptor transfer, and closing it costs another
server call. For a few minutes after entering the world, WoW's three
`Net Queue` threads each create and close an unnamed event thousands of times a
second. On a Galaxy S23+ in Forever that kept `wineserver` at about 40% of a
core, and WoW's two `TACT Task Threads` spun on a lock for most of another core
each.

For the programs listed in `WINE_ESYNC_RECYCLE` (comma separated executable
names, case-insensitive), `NtClose` on an unnamed event keeps the server object
and its `eventfd`. The handle is reset and parked, and the next unnamed event of
the same type and access is that handle again, with no server call. At most 64
handles of each event type are parked per process. Only events that the process
created itself with no name, root directory, security descriptor or inherit
flag qualify. Duplicating a handle or changing its handle flags makes it
ineligible, and closing a parked handle again returns `STATUS_INVALID_HANDLE`.
Another process can duplicate a handle out of WoW without `ntdll` noticing,
which would make a reused event shared. The profile therefore lists only the
WoW executables, and Battle.net, its Chromium processes and Wine's own
services close events as before. Without the variable the patched `ntdll.so`
behaves like the stock one. The variable's value is read once per process, and
the first match is logged to the session's Wine log as
`esync: reusing unnamed events in <exe>`.

Measured in Forever on the S23+ over the first 2.5 minutes in the world, with
the same build for both runs: `wineserver` went from about 41% to 10% of a core
and the WoW process from about 3.6 to 1.8 cores. The `Net Queue` and
`TACT Task Threads` no longer showed up among WoW's busiest threads. The frame
rate did not change, because the game was at its 60 FPS cap. About a million
events were reused per session.

Turning esync off (`WINEESYNC=0`) is not an alternative. In the same
comparison it raised `wineserver` to about 61% of a core.

### How the event reuse ntdll.so was built

- Source: the `wineserver` tree below (the Android patch list, then
  `build-scripts/apply-ge-patches.sh`), plus the `include/wine/asm.h`,
  `dlls/ntdll/thread.c` and `syscall_dispatcher` parts of
  `arm64-copyable-syscalls-grace-wine10.patch`, plus
  `esync-event-reuse-wine10.patch`. The other hunks of the copyable-syscalls
  patch are GE changes that this tree already has.
- Configure in a separate build directory with the `wineserver`'s cross
  configure (NDK r28b, `aarch64-linux-android28-clang`,
  `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES`, `-Wl,-z,max-page-size=16384`), then
  build only `dlls/ntdll/ntdll.so`.
- Without the event reuse patch the same build differs from the earlier
  `ntdll.so` by 232 bytes and has the same exported symbols and library
  dependencies. `ntdll.dll` is unchanged, because the patch touches only the
  unix side.

## Shared CurseForge image pages

Apply `patches/wine/shared-image-wine10.patch` after the event reuse and
Android file owner patches when building both the Unix `ntdll.so` and
`wineserver`. The pair uses the existing Wine mapping protocol.

On 4 KiB hosts, Wine can share the two large read-only sections at the
start of the x64 CurseForge executable across its Electron processes.
The server copies the sections into a temporary memory file at their
virtual offsets and seals it against changes. Each process maps those
pages privately so that writes during loading stay local. Wine releases
the backing when the last mapping and view close. No transformed executable
is stored or launched. The original installer, signature and Chromium
process isolation are unchanged.

Wine retains the ordinary loading path for other programs, images with
shared writable sections, unsupported layouts, larger host pages and
systems where the server cannot prepare a sealed executable mapping.

## The patched wineserver

`patches/wine/server-android-file-owner-wine10.patch` changes how the server
maps a file's Unix owner to a Windows owner. Stock Wine reports a file owned by
another Unix user as owned by Anonymous Logon, with access only for SYSTEM and
Anonymous Logon. Android runs each app as its own user, and every file on
shared storage or an SD card belongs to the media provider, even though the app
has full access. Battle.net checks that it can access an install folder before
it installs, so it refused any folder there with "We couldn't access a folder.
This is usually because you're not logged in as an administrator."
(`BLZBNTAGT0000084B`, issue #20). On Android the patched server reports every
owner as the current user, so those folders get the same permissions as the
ones on `C:`.

Android ignores permission changes on that storage and it has no extended
attributes, so a Windows permission change there still does not persist. The
current user keeps full access, which is what Battle.net checks.

### How the wineserver was built

- Source: the same proton-wine commit as the `ntdll`, with the Android patch
  list from `build-scripts/build-step-arm64ec.sh` applied, then
  `build-scripts/apply-ge-patches.sh`, then the patch above. Initialise the
  `dlls/winedirectaudio.drv` submodule.
- Generated files: `tools/make_requests`, `tools/make_specfiles`,
  `dlls/winevulkan/make_vulkan -x vk.xml -X video.xml` and `autoreconf -if`.
  The regenerated protocol is version 856. The server has 306 request
  handlers, like the one in the layer.
- Host tools: a native `wine-tools` build (`--enable-win64 --without-x`,
  `make __tooldeps__`).
- Cross build: NDK r28b (`aarch64-linux-android28-clang`, the toolchain of the
  patched `ntdll.so`), `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES`,
  `-Wl,-z,max-page-size=16384` and `-Wl,-rpath=/data/data/com.termux/files/usr/lib`.
  Configure with the script's `--prefix`, `--bindir`, `--libdir` and
  `--exec-prefix` (`/home/runner/termuxfs/aarch64/data/data/com.termux/files/usr/../opt/wine`).
  The server finds its `nls` files relative to its own directory, and the
  default Android `bindir` adds an ABI subdirectory that breaks that path.
  Pass `--without-inotify` like the layer, then build only `server/wineserver`.
- Its exported and static symbols match the layer's server, apart from the
  now unused `anonymous_logon_sid` and compiler inlining differences.

## The win32u and user32 WM_COPYDATA backport

`patches/wine/win32u-large-copydata-wine10.patch` backports upstream Wine
commit `05564eb21634` (Wine 10.1), which the Proton 10 branches do not have.
Wine 10.0 packs a `WM_COPYDATA` message's data into the user-mode callback on
the stack, so a large message can overflow it. The patched `win32u` passes data
over 2048 bytes in a separate buffer, and the patched `user32` reads it from
there. A program's tray icon reaches explorer as one `WM_COPYDATA` message with
the icon bitmap, and WowUp 2.25's large Electron tray icon hung the session
before its window appeared (issue #36). Both files must come from the same
build, because each expects the other's message layout.

## Text field focus in win32u

`patches/wine/win32u-text-field-focus-wine10.patch` tells the app when a text
field gets or loses focus, so the Android keyboard can open by itself. A
program associates an input context with its focused window while a text
field such as the WoW chat box has focus, and removes it when typing ends.
`NtUserAssociateInputContext` notices when the focused window's context comes
or goes and sends a UDP packet to the app's `WinHandler` on `127.0.0.1:7947`:
code `0x76`, focused (0 or 1), the name length (u16, little-endian) and the
ASCII executable name. The app only accepts it from loopback and only acts on
WoW executables. `WEHAVEPHONES_TEXT_FIELD_FOCUS=0` in the container
environment turns the report off.

While the field has focus the app keeps a hidden Android text editor focused,
also with a hardware keyboard. Android offers hardware keys to the input method
only then. Keys the input method leaves alone and that type nothing, such as
Ctrl shortcuts and function keys, still go to WoW as they are. Once the field
loses focus every key goes to WoW again. Text without a key, such as Hangul, is
pasted, and `GuestInputQueue` holds Space, Backspace and Enter until the paste
before them is done.

The idea comes from DroidDeck, whose Proton reports the same input context
change from `winex11`. Wine 10 has no `EnableIMEContext` driver call, so the
report lives in `win32u` instead, and `user32.dll` is unchanged.

### How win32u and user32 were built

- Source: the `wineserver` tree above, plus the `WM_COPYDATA` patch. The
  shipped `win32u.so` also has the text field focus patch. `user32.dll` is
  built without it.
- Configure in a separate build directory like the `wineserver`, but with
  FreeType, Fontconfig and Vulkan enabled, because `win32u.so` loads them at
  run time. Use the headers from the Termux tree (`include/freetype2`,
  `include/fontconfig`) and link against the aarch64 `libfreetype.so`,
  `libfontconfig.so` and `libvulkan.so.1` from a phone's
  `imagefs/usr/lib`, placed first on the linker path, so the NDK's
  `libvulkan.so` is not picked up.
- Set `SONAME_LIBFREETYPE` to `"libfreetype.so"` and `SONAME_LIBFONTCONFIG`
  to `"libfontconfig.so"` in `include/config.h`, the names the layer's
  `win32u.so` loads. Keep `SONAME_LIBVULKAN` as `"libvulkan.so.1"`.
- Build only `dlls/win32u/win32u.so` and
  `dlls/user32/aarch64-windows/user32.dll`.
- Their dynamic dependencies, the libraries they load and their exported and
  imported symbols match the layer's files.
