# DeskLink Host (Windows)

Native C++ (Win32 + Direct3D 11 + Media Foundation + WASAPI + WIC + CNG). One 775 KB `.exe`, no runtime to
install.

## Pipeline

```
Desktop Duplication (GPU) -> D3D11 video processor (BGRA->NV12, scale) -> Media Foundation H.264
(NVIDIA/AMD/Intel hardware MFT, Microsoft software MFT as fallback) -> SPS rewrite -> encrypted TCP
```

* Frames are only produced when the screen changes; a few "top-off" frames sharpen the picture after motion stops.
* At most 3–10 frames may be un-acknowledged (scaled to the round-trip time), and the bitrate adapts
  (500 kbps – 20 Mbps). A slow link drops frame rate instead of building up lag.
* The SPS is rewritten (`max_num_reorder_frames = 0`, BT.709 limited) so Android decoders output every frame
  immediately.
* The cursor is **not** drawn into the video: the shape + position are sent separately and the phone draws it,
  so pointer movement feels instant.
* All screens (monitor `0xFE`): every screen is duplicated and copied into its place in one BGRA picture (the
  rectangle around them, black where no screen is), which then goes the same way. Screens on the main graphics card are
  copied on the GPU; a screen on another card, or a turned one, through the CPU. The picture is at most 3840×2160 and
  within the decoder size the phone sends; if it can't be made, a smaller one, then the main screen alone.
* No screen (the monitor switched off, which DisplayPort reports as unplugged, or no monitor at all): Windows keeps
  the last screen on the desktop with no monitor behind it (its display path is "available", forced by the system,
  but the target has no monitor device path) and draws nothing to it, so such screens are left out, and a shown one
  whose monitor goes is noticed within a second. With Parsec's virtual display driver installed, a virtual screen is
  then added while a phone streams and kept alive with a ping every 100 ms, sent from a thread that does nothing else:
  the driver takes its screens away about a second after the last ping, and looking at the display layout can wait
  that long while Windows rearranges the screens. Windows moves the desktop onto it. It goes 2 s after a real monitor
  is back on the desktop, or 30 s after the last stream ends; the driver removes it by itself about a second after the
  pings stop. Should the driver take it away while it's needed (its monitor device gone for a second), a new one is put
  in 1.5 s later (10 s after the third time in a minute), and the capture, which looks for a vanished screen once a
  second, starts again on it.

* Screenshots (`screenshot.cpp`), when the phone asks: the capture thread copies the picture it holds before the video
  processor makes it smaller (one screen: as the panel scans it, turned the right way round on the CPU; all screens:
  the joined picture) into a texture the CPU can read. On a thread of its own, Windows Imaging Component makes it a
  24-bit PNG (a full-HD screen: about 30 ms), which goes to the phone like a file from the PC, marked as a screenshot
  (behind sound and video). With no picture within 3 s the phone is told why instead.

```
WASAPI loopback of the default output (48 kHz 16-bit stereo, converted by Windows) -> Media Foundation AAC-LC
128 kbps -> AUDIO_DATA, ahead of everything else on the wire
```

* Sound (`audio.cpp`), while the phone asks for it and the stream isn't paused: what the PC's speakers play. If
  Windows won't convert, the mix format is taken as it is (44.1 or 48 kHz; float or 16/24/32-bit) and turned into
  stereo here, surround channels mixed in. After a second of quiet, or as soon as Windows hands out nothing (nothing
  plays), the encoder gets silence to push the last sound out and nothing more is sent until there is sound again.
  Another default output (headphones plugged in) is picked up within a second. Without any output (the only speakers
  were the monitor's and it's off), the phone is told so (codec 0) and it looks again every 2 s.
* The session sends sound first: about a second of AAC frames waits at most, and on a slow link the oldest are dropped
  rather than played late.
* While it takes sound it logs a line a minute: the packets Windows handed out (and those it marked silent), the looks
  with sound in them, and the AAC frames sent. A capture that hears nothing shows there.

## Source map

| file | what |
|---|---|
| `main.cpp` | modes: agent (default), `--install`, `--uninstall`, `--service`, self-tests |
| `server.cpp` | TCP listener, handshake (+ the knock required from the internet), AUTH / STATUS_QUERY / pairing, UDP LAN discovery |
| `remote.cpp` | mobile data: UPnP on the home router (port forward, IPv6 pinhole): looked at every 2 min and put back when the router lost it, renewed every 30 min, tried again within seconds after a failure and after a wake-up or network change; the PC's own outside port kept (config `remote_port`); home-vs-internet peers |
| `session.cpp` | one phone connection: reader + writer threads (video before file data), ping, dispatch; the phone's own log lines (`phone:`, what its video decoder did); a side connection (a phone's backup) takes only file messages; a pause may keep the sound |
| `channel.cpp`, `crypto.cpp` | ECDH P-256 + ECDSA host identity + HKDF + AES-256-GCM (Windows CNG) |
| `capture.cpp`, `encoder.cpp`, `h264.cpp` | capture, colour conversion, H.264, flow/rate control, cursor |
| `vdisplay.cpp` | the virtual screen (Parsec VDD) while no monitor is on: added, pinged, taken away |
| `audio.cpp` | the PC's sound: WASAPI loopback of the default output, AAC by Media Foundation, quiet gate |
| `screenshot.cpp` | screenshots: the shown picture at full size as a PNG (WIC), sent like a file |
| `input.cpp`, `desktop.cpp` | `SendInput` injection (absolute mouse, relative mouse for game cameras, VK keys, Unicode text, a phone keyboard's paste as Ctrl+V once the UI thread has put it on the clipboard, a right-click menu closed before it), input-desktop following |
| `files.cpp` | phone→PC into `Downloads\DeskLink`, PC→phone via a file picker on the PC; a phone's backup into `Pictures\DeskLink backup\<phone>` (the phone's folders and dates; what's there already is told, a cut-off file's part is kept to go on from) |
| `ui.cpp`, `strings.cpp` | tray menu, "Shared with …" pill, pairing window, clipboard bridge (EN/ES) |
| `service.cpp` | Windows service + SYSTEM agent in the console session, installer/uninstaller |

## Build

Visual Studio 2022 (Desktop C++ workload):

```bat
build.cmd          :: build\DeskLinkHost.exe
build.cmd test     :: also build\DeskLinkHostTest.exe (console + self-tests + --auto-approve)
```

## Self-tests (test build)

```bat
DeskLinkHostTest.exe --data %TEMP%\dl --test-capture 5 out.h264      :: capture+encode to a file
DeskLinkHostTest.exe --data %TEMP%\dl --test-capture 5 out.h264 1920 1920 30 0 all   :: all screens in one picture
:: with one screen: --fake-screens 3 shows it again as 3 pretend screens (as it is, upside down, turned 90°)
:: --fake-no-screen leaves the monitors out, as if switched off: the capture puts in a virtual screen and shows it
DeskLinkHostTest.exe --data %TEMP%\dl --fake-no-screen --test-capture 5 out.h264
:: --test-drop-virtual 10: 10 s in, the virtual screen is taken away as its driver might; the picture must come back
DeskLinkHostTest.exe --data %TEMP%\dl --fake-no-screen --test-drop-virtual 10 --test-capture 25 out.h264
DeskLinkHostTest.exe --data %TEMP%\dl --test-virtual-screen          :: Parsec VDD: a virtual screen added, kept, replaced, taken away
:: plays a quiet 1 kHz tone through the speakers for 3 s while the sound is taken, then decodes what was sent
:: (Windows' AAC decoder): the tone must come back, and nothing may follow a second of quiet; out.aac to listen
DeskLinkHostTest.exe --data %TEMP%\dl --test-audio 3 out.aac
DeskLinkHostTest.exe --data %TEMP%\dl --test-input                   :: injection checked by swallowing hooks
DeskLinkHostTest.exe --data %TEMP%\dl --test-paste                   :: a keyboard paste: on the clipboard, then Ctrl+V
:: in its place among other keys; typed with Shift+Enter without the clipboard (keys recorded, nothing injected). Runs
:: only with text or nothing on the clipboard, and puts that back (text without its formatting). Also checks which
:: typed text counts as a paste
:: --test-gui-thread <id>, with --no-inject: the thread of a test's own window, whose right-click menu may be closed
DeskLinkHostTest.exe --data %TEMP%\dl --test-home                    :: which addresses count as home, the router's (20 cases)
DeskLinkHostTest.exe --data %TEMP%\dl --test-render-ui %TEMP%\png    :: pairing window PNGs
DeskLinkHostTest.exe --data %TEMP%\dl --bind 127.0.0.1 --port 47910 --no-ui --auto-approve --no-inject
:: with HOST_LOG set to the test host's log, the phone's log line (CLIENT_LOG) must be in it; with HOST_NO_INJECT=1
:: (only for a host started with --no-inject, which logs keys instead of typing them) a PASTE and a TEXT with a line break are sent and their keys checked
set HOST_LOG=%TEMP%\dl\host.log
set HOST_NO_INJECT=1
node tools\testclient.mjs 127.0.0.1 47910 %TEMP%\work                :: 41 end-to-end protocol checks (sound and a
                                                                     :: screenshot too, kept as shot.png in the work folder;
                                                                     :: a backup on a side connection, files under %TEMP%\dl\backup;
                                                                     :: a quiet tone plays for 4 s: the sound kept while paused;
                                                                     :: a device taking the PC over from another)
:: meanwhile, from android\: the phone app's backup service and session screen against that host (4 checks)
gradlew :app:testDebugUnitTest --tests com.desklink.app.BackupAndStayLiveTest -Phost=127.0.0.1:47910 -Phostdata=%TEMP%\dl
:: and the phone and a stand-in TV taking the PC from each other (2 checks)
gradlew :app:testDebugUnitTest --tests com.desklink.app.TakeOverLiveTest -Phost=127.0.0.1:47910
```

`--data` keeps test identities, logs and received files out of the real profile.

A check that needs the test host's clipboard runs it in a window station of its own, which has a clipboard apart from
the desktop's and shows nothing on screen (`tools\StationRun.cs`; the capture gets no picture there, the log says
`DuplicateOutput failed`, everything else works):

```bat
%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe /nologo /out:build\StationRun.exe tools\StationRun.cs
:: stays until the host ends (end it with taskkill, or give it --exit-after <seconds>)
build\StationRun.exe wait - build\DeskLinkHostTest.exe --data %TEMP%\dl --bind 127.0.0.1 --port 47910 --auto-approve --no-inject
:: meanwhile, from android\: the phone app's session screen sends its clipboard to that host (4 checks)
gradlew :app:testDebugUnitTest --tests com.desklink.app.SendClipboardLiveTest -Phost=127.0.0.1:47910 -Pstation=<full path of StationRun.exe>
```

Mobile data, still only on 127.0.0.1 (test builds never look for the real router):

```bat
:: talk UPnP to a fake router at this URL instead of discovering one
DeskLinkHostTest.exe ... --upnp-url http://127.0.0.1:47999/rootDesc.xml
:: treat every peer as coming from the internet: the knock rules apply
DeskLinkHostTest.exe ... --peers-are-internet
:: log the mouse and keys a phone sends instead of injecting them (the desktop is left alone)
DeskLinkHostTest.exe ... --no-inject
:: treat 127.0.0.1 as this PC's router (pairing from it is refused)
DeskLinkHostTest.exe ... --router-is-loopback
:: ask the router 60 times as often (a look every 2 s instead of every 2 minutes)
DeskLinkHostTest.exe ... --remote-fast
:: this many seconds in, act as if the network changed (Windows' own signal can't be made in a test)
DeskLinkHostTest.exe ... --test-network-change 2
:: the forwarding against a fake router (34 checks, about a minute; ports 47910 and 47999 on 127.0.0.1): kept up, put back
:: when the router loses it or moves, asked for again soon after a failure, renewed where the router answers 718, the
:: PC's own outside port kept, its own older forwarding replaced, nothing of anyone else's touched
node tools\remotetest.mjs build\DeskLinkHostTest.exe %TEMP%\remotetest
:: the real router, asked only what changes nothing: found through each adapter that leads to a router (and with
:: only the question sent straight to it), its description, its internet address
DeskLinkHostTest.exe --data %TEMP%\dl --test-find-router
```

## Files on disk

* user mode: `%LOCALAPPDATA%\DeskLink\config.txt` + `host.log`
* service mode: `%ProgramData%\DeskLink\` (ACL: SYSTEM + Administrators only), exe in `%ProgramFiles%\DeskLink\`
* `config.txt` holds the PC identity key (DPAPI-encrypted) and the linked phones (only SHA-256 of their tokens).
