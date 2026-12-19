# DeskLink - control your PC from your phone

A lightweight remote desktop made of small programs, with no browser, no Chrome, and no cloud account:

| part | file | size |
|---|---|---|
| Windows host (your PC) | `dist/DeskLinkHost.exe` | 777 KB (version 2.14), no install required to try |
| Android app (your phone) | `dist/DeskLink.apk` | 216 KB (version 2.18) |
| TV app (Google TV, Android TV) | `dist/DeskLink-TV.apk` | 105 KB (version 1.1) |

On GitHub, the three files are attached to the latest release (*Releases*, on the right of the repository page) rather than
kept in the code.

## Preview

On the phone. The app's own code drew these pictures (on a PC, with Robolectric); the PC's screen in them is a
stand-in.

| Your PCs | Connected | The ⋮ menu |
|---|---|---|
| <img src="docs/phone-pcs.png" alt="The list of PCs, with OFFICE-PC online" width="240"> | <img src="docs/phone-session.png" alt="Connected: the PC's screen with the pointer, the top bar (with the screenshot camera) and the shortcut bar" width="240"> | <img src="docs/phone-menu.png" alt="The ⋮ menu: send and get files, send the clipboard, screen, Ctrl+Alt+Del, lock, Task Manager, Settings, Disconnect" width="240"> |

| All screens at once | Gaming mode |
|---|---|
| <img src="docs/phone-all-screens.png" alt="Two screens side by side, as Windows arranges them" width="400"> | <img src="docs/phone-gaming.png" alt="The on-screen gamepad over a game" width="400"> |

| A gaming profile's buttons | Settings: Gaming mode | Settings: staying connected, a backup under way |
|---|---|---|
| <img src="docs/phone-bindings.png" alt="The binding editor: what each button does on the PC" width="240"> | <img src="docs/phone-settings-gaming.png" alt="The Gaming mode settings" width="240"> | <img src="docs/phone-settings-backup.png" alt="Settings: Stay connected in the background, and Back up photos and videos with a backup under way (how many, how much, Stop)" width="240"> |

On a TV (DeskLink TV, section 5), drawn the same way at a 1080p TV's size. The blue ring is where the remote is.

| Your PCs | Add a PC | The code to compare |
|---|---|---|
| <img src="docs/tv-pcs.png" alt="DeskLink TV: the list of PCs, OFFICE-PC online and STUDIO-PC offline, Add a PC and Settings" width="280"> | <img src="docs/tv-add.png" alt="DeskLink TV: Add a PC, with the PCs found on the network and a field for an address" width="280"> | <img src="docs/tv-pairing.png" alt="DeskLink TV: the 6-digit code to compare with the PC's" width="280"> |

| Connecting | Connected | The bar (Back on the remote) |
|---|---|---|
| <img src="docs/tv-connecting.png" alt="DeskLink TV: connecting to OFFICE-PC, with Cancel" width="280"> | <img src="docs/tv-session.png" alt="DeskLink TV: the PC's screen on the TV, with the PC's pointer and the small tab at the top" width="280"> | <img src="docs/tv-bar.png" alt="DeskLink TV: the bar, with the PC's name above Keyboard, Game controls, Next screen, Settings, Disconnect and Hide" width="280"> |

| Game controls on | Settings | Settings, from the bar |
|---|---|---|
| <img src="docs/tv-bar-game.png" alt="DeskLink TV: the bar with Game controls on" width="280"> | <img src="docs/tv-settings.png" alt="DeskLink TV's settings: pointer speed, momentum, and what the remote's buttons do with the game controls on" width="280"> | <img src="docs/tv-session-settings.png" alt="The same settings beside the PC's screen" width="280"> |

| Another device has the PC |
|---|
| <img src="docs/tv-busy.png" alt="DeskLink TV: Pixel 8 is controlling this PC right now, with Close and Take over" width="280"> |

Linking a phone, on the PC: DeskLink waits for the phone, shows the code to compare, and the phone is linked.

| Waiting for a phone | The code to compare | Linked |
|---|---|---|
| <img src="docs/pc-pair-waiting.png" alt="DeskLink on the PC waiting for a phone to pair" width="280"> | <img src="docs/pc-pair-request.png" alt="A phone asking to pair, with the 6-digit code to compare" width="280"> | <img src="docs/pc-pair-done.png" alt="The phone is linked" width="280"> |

## 1. Set up the PC (once per PC)

1. Copy `DeskLinkHost.exe` to the PC and double-click it.
   * The file isn't code-signed, so Windows may show *"Windows protected your PC"*. Click **More info → Run anyway**.
   * If the firewall asks whether DeskLink Host may use the network, click **Allow**.
2. The **Pair a phone** window opens. Click **Install** (recommended) and accept the admin prompt. Installing makes DeskLink:
   * start with Windows, before anyone signs in;
   * work on the lock screen and on administrator (UAC) prompts;
   * offer **Ctrl+Alt+Del** from the phone.

   You can also skip installing. It then runs until you exit it, from the tray icon next to the clock; use the tray menu's
   *Start with Windows* option to keep it running after a reboot.

## 2. Set up the phone

1. Copy `DeskLink.apk` to the phone (USB, Google Drive, or send it to yourself) and open it.
   * Android asks to allow installing apps from that source; allow it.
   * Play Protect may warn about an unknown developer; tap **Install anyway**.
2. Open **DeskLink → Add PC** and pick your PC from the list (same Wi‑Fi). You can also type its IP address.
3. The phone shows a 6‑digit code, and the PC shows a window with the same code. If they match, click **Allow** on the PC.

**Updating the app:** open the new `DeskLink.apk` over the installed one. Your linked PCs and settings are kept.

**Updating the PC:** double-click the new `DeskLinkHost.exe`. If DeskLink is installed, it asks *Update it to this
version?*; click **Yes** and accept the admin prompt. Linked phones are kept.

**Settings**: ⚙ next to *DeskLink* on the main screen, or ⋮ → *Settings* during a session (there it opens over the
picture, the session carries on, and changes apply right away). One page:

| section | settings |
|---|---|
| Pointer | *Pointer speed* (1 to 9, default 3), *Glide* (off, or 1 to 9, default 5), *Invert scrolling* |
| Keyboard | *Predictive text* (on by default), *Ctrl, Shift and Alt* (a tap keeps one pressed, the default; or pressed only while held) |
| Gaming mode | *Pad type* (DualShock: the analog stick, default; or Digital: the D-pad), *Camera speed*, *Names on the controls* (always, for 5 seconds when Gaming mode starts, or off), *Line thickness* (1 to 5, default 3; 5 = the icons as drawn), *Opacity* (20 to 100 %), *Stick look* (ring, arrows and ball; ring and ball, the default; or the ball only), *Arrow color* (white by default), *Colored buttons*, *Profiles…* |
| Picture | *Quality* (Auto, High, Balanced, Data saver), *Full screen*, *Show stats*, *Short notes* |
| Sound | *Play the PC's sound* (on by default) |
| Connection | *Stay connected in the background* (off by default; 2.17) |
| Clipboard | *Sync clipboard* (on by default) |
| Backup | *Back up photos and videos* (2.17) |
| Security | *Lock with fingerprint* (Android 10 and later) |
| Help | *Gestures* |

*Lock with fingerprint* is off unless you turn it on. Then DeskLink covers its screen and asks for your fingerprint (or
the phone's PIN or pattern) when you open it, and again after 30 s in the background. It needs a screen lock on the
phone.

That phone is now linked to that PC. The app keeps a list of linked PCs, each with a live status: **Online**,
**Online · in use by …**, **Locked**, or **Offline · last seen 2 h ago**. Use the pencil to rename a PC and the trash can to forget it.
Long-press a PC to edit its addresses. Pull the list down to check every PC again right away.

Every menu and question in the app is DeskLink's own (a card that slides up, a card in the middle, or a page), in the
app's colors, rather than Android's stock pop-ups. Back closes the top one.

## 3. Using it

**Pointer** (trackpad mode, same as Chrome Remote Desktop)

| gesture | does |
|---|---|
| drag one finger | move the pointer |
| let go while moving | the pointer glides on and slows down, like a flung list: the faster you let go, the further it goes. Stop before lifting and it stays put; touch the screen to stop a glide. How far it glides is Settings → *Glide* (off to 9; 5 is how it was before) |
| tap / double tap | click / double click |
| **two-finger tap** | **right click** |
| three-finger tap | middle click |
| **two-finger drag up/down** | **scroll** (natural direction; *Invert scrolling* in Settings). Let go while moving and it keeps scrolling and slows down, like a flung list; touch the screen to stop it |
| touch & hold then drag, or double-tap & drag | drag / select text. When the hold takes (after about half a second), a ring pops up round the pointer and fades, and the phone buzzes; letting go there is a click. To go further, put another finger down and lift the first: the new finger carries the drag on. It ends when the last finger lifts |
| pinch | zoom in / out around your fingers. Only the picture zooms; the pointer stays the same size. If zooming in leaves the pointer off the screen, the pointer moves to the nearest edge and the picture stays where you zoomed |
| three-finger swipe up / down | show / hide the keyboard |

**Pointer speed**: Settings → *Pointer speed*, a slider from 1 to 9. The default is 3 (since 2.2; it was 5), and 6 is
version 1.0's speed. A 5 left over from before becomes 3 once; any other speed you chose is kept.

**Touch modes**: the mode button in the top bar goes Trackpad → Direct touch → Gaming mode with each tap. Touch and hold
it to pick one, including a Gaming mode profile. *Direct touch*: tap where you want to click, long-press = right click.

**Sound**: what the PC's speakers play comes out of the phone, as media, so the phone's volume keys set it. It's on by
default (Settings → *Sound* → *Play the PC's sound*) and needs DeskLink 2.7 on the PC. It goes with the picture: it
stops while DeskLink is in the background, and after a second of quiet nothing is sent, so a silent PC costs no data
(about 1 MB a minute while sound plays). If the PC's only speakers are its monitor's and the monitor is off, the PC has
no sound output, and the sound comes once there is one (headphones plugged in, say).
The sound plays a little after it comes: 150 ms at first. When some of it is held up on the way, that wait grows to
the longest hold-up plus 60 ms (at most 0.7 s), so the same hold-up doesn't cut it again; it comes down by a quarter
when the PC goes quiet after 3 minutes with nothing held up. If the sound runs out anyway, it waits that long again
before it plays on, instead of playing in bits. While a session is on screen, the phone asks Android for low-latency
Wi-Fi (2.18).

**Bottom-right buttons** (always there, never hidden with the toolbar):

| button | does |
|---|---|
| ⌨ keyboard | show / hide the phone keyboard |
| shortcut keys | show the shortcut bar, keyboard open or not (highlighted while on; on by default); tap again to hide it, also while the keyboard is open |

**Keyboard**: the phone's normal keyboard, never a PC layout. Every key reaches the PC immediately, with no "type then
press Enter" step, and nothing is lost if no text field was selected. **Back hides the keyboard.** When the keyboard is
closed, Back asks before disconnecting instead of closing the app. If you leave DeskLink with the keyboard open (home
screen, another app, the notification shade), it opens again when you come back.

**Pasting from the phone's keyboard** (its clipboard, or a paste suggestion): the text is pasted on the PC, not typed,
so a line break in it doesn't send a chat message. With *Clipboard* on (Settings → Clipboard), PC 2.10 or later puts the
text on its clipboard and presses Ctrl+V, the way a paste on the PC works; the PC's clipboard then holds that text.
With *Clipboard* off, or with an older PC, the text is typed and each line break is Shift+Enter, a new line in chats
where Enter sends. The keyboard's text counts as a paste when it's more than one character with a line break, or the
phone's clipboard as DeskLink last saw it. From 2.14, a paste that the keyboard hands over in pieces (a line, Enter, the
next line, a few ms apart) counts as one. From PC 2.11, so does typed text with line breaks inside it, which is how phones
before 2.13 send a paste. If you right-clicked first, PC 2.11 closes that menu (when Windows reports it) before the text
goes in: an open menu would swallow it. A word and Enter are still typing, and Enter sends.

**Shortcut bar** (shown while the button above is on: at the bottom of the screen, or above the keyboard, sliding with
it; with the button off it doesn't show, not even with the keyboard).
It's a row of four group buttons that never scrolls. Tap a group to show its keys in a row above it, and tap it again
to hide them; the bar remembers which group you left open. A key only fires when your finger lifts without sliding,
so dragging across the bar never presses anything.

| group | keys |
|---|---|
| Edit | Undo, Redo (Ctrl+Z, Ctrl+Shift+Z), Cut, Copy, Paste (Ctrl+X, Ctrl+C, Ctrl+V) |
| Ctrl Alt | Ctrl, ⇧ Shift, Alt, ⊞ Win (Shift and Win as icons). Ctrl, Shift, Alt: tap = stays pressed until you tap it again, and its name shows on the group button while another group is open; touch and hold = pressed while held. With Settings → Keyboard → *Pressed only while you hold it*, a tap doesn't lock: the key is pressed while your finger is on it, and a quick tap is a plain press. Win never stays pressed: a tap is a plain press (it opens Start), and touch and hold = pressed while held, for Win + a key. Nothing is sent to the PC until it's a tap or a hold, so a drag that starts on Win doesn't open the Start menu |
| Esc Tab | Esc, Tab, Space, Del (Tab, Space and Del as icons; Space and Del repeat while held). Space is the real Space key, for games, video players and buttons: the phone keyboard's space arrives on the PC as typed text, which those ignore, and with predictive text it may pick a suggestion first. The phone keyboard's ⌫ is Backspace, which deletes to the left; Del deletes to the right, or the files selected in File Explorer |
| ← ↑ ↓ → | the arrow keys (hold to repeat) |

*Predictive text* (Settings → Keyboard, on by default): the keyboard's word suggestions, autocorrect and swipe typing;
corrections are replayed on the PC, retyping only what changed. The keyboard sees the text typed since the PC's caret
last moved (a click, the arrow keys, Enter), so it can go back over the word it just typed.

**Top bar**: the PC's name, the connection dot and ping, and buttons for the touch mode (trackpad, direct touch or
Gaming mode), the PC's screens, a screenshot (the camera) and the ⋮ menu. The screen buttons appear when the PC has more
than one screen:
* **All screens** (two screens) shows every screen at once, laid out as Windows arranges them, black where there's no
  screen. Pinch to look closer. Tap it again, or the one-screen button next to it, to go back to the screen you were on.
  It needs DeskLink 2.3 on the PC.
* **Next screen** (a screen and an arrow) goes to the next screen to the right, and after the last one back to the
  first.

**Screenshot** (the camera in the top bar): the PC takes the screen you're looking at (with *All screens*, all of
them) and sends it to the phone as a picture, saved in `Pictures/DeskLink`, where the gallery finds it. A note says
*Screenshot saved*, with *Open*. It's the PC's own picture at its full size, sharper than the video, the whole screen
however far you zoomed in, and without DeskLink's buttons or the pointer (like Windows' own screenshots). Over mobile
data it costs what the picture weighs: a few hundred KB for a plain desktop, a few MB for a screen full of photos. It
needs DeskLink 2.8 on the PC; with an older one the camera doesn't show.

A short note at the bottom says which screen is showing (*Screen 2 of 2*, counting from the left). Notes like it, and
the ones after switching the touch mode or turning the shortcut bar on or off (*Shortcut bar shown*), can be turned off
in Settings → Picture → *Short notes* (on by default). Messages about files and from the PC still show. The ⋮ menu has
*Send files to PC*, *Get file from PC*, *Send clipboard*, *Screen* (all of them or one, with several monitors),
*Ctrl+Alt+Del*, *Lock PC*, *Task Manager*, *Settings* and *Disconnect*. The bar stays on screen, and the picture sits below it rather than under
it. Hide it with **˄**; the
**˅** at the top of the screen brings it back. DeskLink remembers which you chose. While connecting or reconnecting it's
always shown.

**Gaming mode** (the third touch mode, after Trackpad and Direct touch): an on-screen gamepad over the picture, laid
out like a controller held sideways. The analog stick is bottom left, △ ○ ✕ □ bottom right, and L1 L2 and R2 R1 in
the top corners. The bottom middle row is L3, Select, Start and R3; in portrait it moves above the pad. Holding a
control holds its key or mouse button down on the PC. The buttons and the D-pad use PlayStation-style icons (from
Kenney's free *Input Prompts* pack, CC0) as vector drawables: a few kilobytes, sharp at any size, drawn as outlines.
Their look can be adjusted in Settings → Gaming mode:

* *Line thickness*: 1 to 5. The lines are part of the icons' shapes, so DeskLink thins them when it draws each icon
  once into a picture: each outline shrinks a little on both sides. The tiny SELECT and
  START letters are thinned less. The stick's ring and the names on the controls follow the same setting (light,
  regular or medium letters). The default, 3, is a bit thinner than drawn; 5 is the icons as drawn.
* *Opacity*: 20 to 100 %, for the whole gamepad.
* *Stick look*: the ring with its arrows and corner marks, the ring alone (the default), or only the ball. *Arrow
  color* picks the arrows' color, white by default and first in the list. It also lights the D-pad's arms while
  held.

* **The stick** (*Pad type: DualShock*, the default) looks like an emulator's DualShock stick: a ring and a ball that
  follows your thumb, out past the ring to the corners (arrows and corner marks can be added under *Stick look*). It presses
  the Up / Down / Left / Right keys (W A S D), but steers smoothly. The nearest key stays down and the next one round is
  tapped, more of the time the further the stick leans. In most third-person games the character then heads in
  between, which a keyboard can't otherwise send. The taps come as fast as games reliably see them (at least two
  frames at 60 fps each way), so the small zig-zag that tapping makes stays as small as it can. *Pad type: Digital*
  (Settings → Gaming mode) gives the 8-way D-pad instead, whose diagonals hold two keys.
* **The camera**: the empty space between the controls is the right stick. While a game hides the pointer (it's
  playing, not in a menu), sliding a finger there turns the game's camera, like a mouse. Taps there do nothing then;
  the buttons click. In menus, where the pointer shows, it moves the pointer as usual. *Camera speed* is in Settings
  → Gaming mode. This needs DeskLink 2.1 on the PC, which sends real mouse movement.
* Each profile has its own name and its own bindings. Tapping the mode button into Gaming mode uses the profile in
  use. To pick another, touch and hold the mode button: each profile has its own *Gaming mode · name* line.
* *Edit profiles…* (at the end of that list, or Settings → *Profiles…*) opens the profiles, in a card that slides up.
  Each one has a gamepad icon, a green check on the one in use and a ✎ button. Tap a profile to use it, ✎ to change
  it, *New profile* for a new one (a copy of the one in use).
* A profile's page is laid out like a game's controller settings: tiles for the stick and D-pad directions, △ ○ ✕ □,
  the shoulder buttons and the middle ones, each with its icon and what it does. Tap one to pick from a keyboard-like
  picker (mouse buttons, common keys, arrows, letters, numbers, F1–F12, more, or *Nothing*). ✎ at the top renames it.
  The red trash can deletes it after asking, and the last profile can't be deleted.
* *Names on the controls* (Settings → Gaming mode): what each control does is written next to it. By default the names
  show for 5 seconds each time Gaming mode starts (or another profile is picked) and then fade away. *Always* keeps them
  and *Off* never shows them.
* *Colored buttons* (Settings → Gaming mode): △ green, ○ pink, ✕ blue, □ purple instead of white.

The first profile, *Default*:

| control | does |
|---|---|
| stick / D-pad | W A S D |
| □ ○ △ | left, right and middle click, wherever the pointer is |
| ✕ | Space |
| Start / Select | Esc / Tab |
| L1 / R1 | Q / E |
| L2 / R2 | Shift / Ctrl |
| L3 / R3 | nothing yet (drawn faint until you give them a key) |

While Gaming mode is on, the bottom-right buttons step aside; three fingers up still opens the keyboard. Games that
ignore simulated input (some anti-cheat systems) won't see the controls. With a PC still on 2.0, the camera doesn't
follow the finger, because that version only moves the pointer to exact screen positions.

**Anti-cheat** (Easy Anti-Cheat and others): DeskLink presses keys and moves the mouse with Windows' standard
`SendInput`, the same way on-screen keyboards and other remote-desktop tools do. It doesn't touch games: no drivers,
no reading or changing a game's memory, nothing loaded into a game. Most games take that input. Some anti-cheat
systems ignore simulated input, and then the controls do nothing in that game. Whether a game's anti-cheat could also
flag it is up to that game and can't be promised, so avoid it in competitive online games you care about.

**Clipboard**: copy on one side and paste on the other, in both directions (Settings → Clipboard). The newest copy
wins:
* Copy something in any app on the phone, then go back to DeskLink: it goes to the PC as soon as DeskLink is on screen
  (Android lets an app read the clipboard only then), so pasting on the PC pastes it. The shortcut bar's **Paste** sends
  it first too.
* Copy something on the PC: it reaches the phone right away.
* When DeskLink connects, the phone gets the PC's clipboard, unless you copied something on the phone since DeskLink
  last looked. Then the phone's copy goes to the PC instead.

Text that password managers mark as private is never sent by itself.

⋮ → **Send clipboard** (2.16) sends the text on the phone's clipboard to the PC's clipboard when you tap it, whatever
went before: a copy that was sent already, text that came from the PC, text marked private, and with *Sync clipboard*
off too. A note says *Sent to the PC's clipboard*; paste on the PC as usual. With no text on the phone's clipboard
(nothing, or a picture) nothing is sent, and the note says so.

**Files**
* ⋮ → **Send files to PC**: pick files. They are saved on the PC in `Downloads\DeskLink` and a notification appears.
* ⋮ → **Get file from PC**: a file picker opens on the PC screen; choose the file with the remote pointer. It is saved on the
  phone in `Downloads/DeskLink`. *Open* on its note opens it in the phone's app for that kind of file; an APK goes to
  Android's installer (2.17; Android may first ask to allow installing apps from DeskLink). When no app on the phone
  opens that kind of file, the note says so.
* From any app: **Share → DeskLink → Send to PC**.
* Screenshots (the camera in the top bar) are saved on the phone in `Pictures/DeskLink`.

**Backup of the photos and videos** (phone 2.17, PC 2.12): Settings → *Back up photos and videos*. Every photo and
video on the phone goes to the PC, into `Pictures\DeskLink backup\<the phone's name>`, in the phone's own folders
(`DCIM\Camera`, `Pictures\Screenshots`, `WhatsApp\Media\…`; a memory card's under `SD card`), each with the date it
has on the phone. Nothing is taken off the phone.
* The first time, Android asks to let DeskLink see the photos and videos (and, from Android 13, show notifications).
* It runs with a notification (how many, how much, *Stop*), also with the screen off or in another app, on its own
  connection: a session to the same PC can be open at the same time, and nothing shows on the PC while it goes.
* Only over Wi-Fi: on mobile data it waits, and goes on when Wi-Fi is back. A dropped connection is taken up again by
  itself; a file cut off goes on from where the PC got to.
* The next time, only what isn't on the PC yet goes. A file of the same name that's a different one is kept beside the
  first as `name (1).jpg`.
* At the end the PC shows one notice (*Backup from …: N photos and videos saved*; clicking it opens the folder), and
  the phone one notification: *Backup done*, or *Backup stopped* with *Continue*.
* When the PC's Pictures folder is in OneDrive, the backup goes to the `Pictures` folder in the user's own folder
  instead, so it doesn't go up to the cloud.

**Stay connected in the background** (phone 2.17, Settings → Connection): leaving DeskLink, or locking the phone,
doesn't end the session. The PC's sound keeps playing on the phone (PC 2.12; older PCs keep the connection but stop
the sound), and a notification *Connected to …* says so, with *Disconnect*. A dropped connection comes back by itself.
Back in DeskLink, the picture is there again.

**Connection status**: a dot in the toolbar (green, yellow, or red) plus the ping in ms. If the connection drops, the picture
is dimmed with *Connection lost — reconnecting…* and touches are ignored until it's back. It reconnects on its own and
never shows a frozen screen as if it were live. When you leave the app the stream pauses; coming back resumes it, or
reconnects if needed. After 60 s in the background it disconnects, unless *Stay connected in the background* is on.

**On the PC**: a small **● Shared with Galaxy S23 [Stop]** pill sits in the bottom-right corner. It shows the phone's name,
not your email; you can drag it anywhere, and **Stop** ends the session. It is only for whoever is at the PC: screen
recordings (OBS and the like), screenshots, screen sharing and the phone's own picture of the PC leave it out (Windows 10
2004 or later). The PC and its screen stay awake while a phone is connected.

**With the PC's monitor off**: switching off a monitor on DisplayPort (and some on HDMI) looks to Windows as if it was
unplugged. Windows keeps its screen on the desktop, with nothing behind it, and draws nothing to it, so there's no
picture to send. DeskLink can show a virtual screen instead, made by Parsec's free virtual display driver; Windows
then moves the desktop onto it. Install the driver once on the PC: download
[parsec-vdd-0.45.0.0.exe](https://builds.parsec.app/vdd/parsec-vdd-0.45.0.0.exe) from Parsec and run it (it asks for
admin). If that version doesn't work on the PC, use [0.41](https://builds.parsec.app/vdd/parsec-vdd-0.41.0.0.exe).
Then:
* A phone that connects while no monitor is on shows *The PC's monitor is off. Starting a virtual screen…* for a
  moment, then a 1920×1080 virtual screen with the PC's windows on it.
* Switch the monitor back on and the virtual screen goes 2 seconds later; the windows move back to the monitor.
* Should the driver take the virtual screen away while the phone is connected, DeskLink puts in a new one: the phone
  shows *Starting a virtual screen…* for a few seconds, then the picture again.
* After the phone disconnects, the virtual screen stays 30 seconds (a phone that reconnects gets it back), then goes.
  If DeskLink stops, the driver removes it within about a second.
* Without the driver, the phone says *The PC's monitor is off or unplugged*.

It needs DeskLink 2.6 on the PC. The driver is Parsec's own (closed source), so DeskLink doesn't include it. A dummy
plug (a DisplayPort or HDMI "headless display emulator") in a free port of the graphics card also works, with no driver.

**If the picture doesn't come** (*Waiting for the screen…* while the PC sends it): the phone's video decoder can take
the picture and show nothing. Since 2.12, after 4 seconds of that the phone tries its next decoder, its software one
last (slower, more battery). Since 2.15 it tries the faster one again by itself, with no message: a decoder that failed
(no picture, or it wouldn't start) is tried last for 2 minutes, then twice as long after each further failure in a row,
up to an hour; after that the phone switches back to it, also in the middle of a session, and gives it 2 seconds to
show a picture. Once a decoder has shown pictures for a minute, its failures are forgotten. *Show stats* names the
decoder in use, also over the waiting screen, and with DeskLink 2.9 on the PC every decoder change is written to the
PC's log (lines with `phone:`).

## 4. Away from home (mobile data)

DeskLink connects the phone straight to the PC, with no server in between. At home that's Wi‑Fi. Away from home the PC
opens the way in by itself, with nothing else to install:

* **The router**: DeskLink asks it (UPnP) to forward DeskLink's port, TCP 47810, to the PC. Where the router supports
  it, DeskLink also asks it to let IPv6 connections to the PC through. Every 2 minutes DeskLink looks whether the
  router still forwards the port, and asks again at once if it doesn't (a router may lose it when it restarts). It
  renews it every 30 minutes, asks again a few seconds after the PC wakes up or its network changes, tries again 15
  seconds after a failure (then less often, down to every 5 minutes), and undoes it when DeskLink stops. With two PCs
  behind one router, the second gets another outside port (48817, 49817…); from then on each PC asks for its own port
  first, so that the port its phones know stays the same.
* **The phone**: after updating, connect once at home. The PC then tells the phone its internet address, and from then
  on the phone tries it whenever Wi‑Fi can't reach the PC.

The PC's tray menu says what worked, for example *Mobile data: ready (181.x.x.x)*. If the phone can't reach the PC over
mobile data, its *Can't reach* screen says the likely reason and what to do, from what the PC last reported. It can't
work when:

* **UPnP is off on the router**: turn it on in the router's settings, or forward TCP 47810 to the PC yourself.
* **Your internet company shares one address between many homes (CGNAT)**: then only IPv6 can work, and only if the
  router lets IPv6 in.
* **The phone's carrier has no IPv6**, and IPv6 is the only way in.

In those cases Tailscale works everywhere: it's free; install it on the PC and on the phone and sign in with the same
account on both. To turn mobile-data access off, use the PC's tray menu → *Allow access over mobile data*.

Only paired phones get in from the internet. A connection from outside must start with a one-time proof made with the
phone's secret (a "knock"), and anything else is dropped before DeskLink reads it. A new phone can only be paired at
home.

## 5. On a TV (DeskLink TV)

`DeskLink-TV.apk` is a separate app for TVs with Google TV or Android TV (a Chromecast with Google TV, for example). It
installs next to the phone app and doesn't change it. The PC side is the same DeskLink Host.

**Installing it**
1. Turn on the TV's developer options: on Google TV, *Settings → System → About*, then press OK on *Android TV OS
   build* seven times.
2. Copy `DeskLink-TV.apk` to the TV (a USB stick, for example) and open it with a file manager on the TV. The first
   time, the TV asks to allow installing apps from that file manager; allow it.
3. *DeskLink TV* is in the TV's apps. Open it → **Add a PC**, and pair it as a phone is paired: on the PC, DeskLink
   Host → *Pair a phone*, check the code, **Allow**.

**Using it**
* A keyboard with a touchpad (the small wireless kind with a USB dongle): the touchpad moves the PC's pointer, and its
  clicks, right clicks and scrolling go to the PC. The keys are the PC's keys, held down as long as you hold them (in
  a game, W walks), and the TV's on-screen keyboard doesn't come up for them. Play/pause, next and previous go to the
  PC as its media keys; the volume keys set the TV's volume. A mouse works the same way.
* The TV's remote: the arrows move the PC's pointer (slowly at first, faster the longer you hold them), OK clicks,
  holding OK right-clicks, and holding OK while you press an arrow drags. While a game hides the PC's pointer, the
  arrows turn its camera.
* **Game controls**, for a remote with only arrows, OK and Back: each of those buttons becomes a key, a mouse button or
  a turn of the camera, held as long as you hold the button. At first Up is W (walk forward), Down is S, Left and Right
  turn the camera, and OK is the left mouse button, as in a first-person game. Back still opens the bar, where *Game
  controls* turns them off again.
* **Back** on the remote opens DeskLink's bar at the top: *Keyboard* (the TV's on-screen keyboard, for typing on the
  PC), *Game controls*, *Next screen* (when the PC has more than one), the gear (Settings), *Disconnect*, and the
  arrow that hides the bar. Back closes it again. With a mouse, the small tab at the top opens it.
* **Settings** (in the list of PCs, and the gear in the bar): *Pointer speed* (1 to 9; 5 is 1.0's speed), *Momentum*
  (off to 9: how far the pointer carries on after you let go of an arrow; off at first; 1.0 had none), what each button
  does with the game controls on (W, A, S, D, the arrow keys, Space, Enter, E, F, Q, R, Shift, Ctrl, Tab, Esc, a left
  or right click, turn left or right, look up or down), *Camera speed* (how fast those turns go), and *The PC's
  sound*. They're kept on the TV; the phone keeps its own.
* The PC's sound plays on the TV.
* When a phone or another TV is using the PC, the TV says which one, and **Take over** takes the PC from it (PC 2.14).
* Files, the clipboard, screenshots and Gaming mode are the phone app's; the TV app doesn't have them.

## Family use

Each person runs `DeskLinkHost.exe` on their own PC and pairs their own phone. A PC accepts only phones that someone
approved **on that PC** by clicking Allow, so sharing a Wi‑Fi network doesn't let anyone control another person's PC. A phone can
link several PCs, and a PC can link several phones. One phone or TV controls a PC at a time. With PC 2.14, phone 2.18
and TV 1.1, the others see which one, and *Take over* takes the PC from it; the one that loses it says who took it and
doesn't take it back by itself. Older versions only say the PC is in use.
To unlink a phone, open the tray icon on the PC → **Linked phones** → click the phone.

## Security, in short

* Each connection does a fresh ECDH (P‑256) key exchange and is encrypted with AES‑256‑GCM.
* The PC proves its identity with a key that the phone pinned at pairing, so a fake "PC" on the network is rejected.
* Pairing needs the 6‑digit code comparison and a click on the PC. A commitment scheme stops a man-in-the-middle
  from forcing matching codes.
* The phone holds a 256‑bit secret, and the PC stores only its SHA‑256. The PC's key is DPAPI-encrypted.
* From the internet, a connection must start with a knock made with a paired phone's secret. It is valid only within
  10 minutes of the PC's clock and only once, and anything else is dropped before the handshake. Ten failed tries
  block that address for 10 minutes. New phones can only be paired on the home network, and never from the router's
  own address (some routers pass connections from the internet on to the PC under it).
* Home means this PC's own network, or its own Tailscale: a 100.x address counts as home only when the connection
  comes in through this PC's Tailscale address. Some internet companies give their customers 100.x addresses too;
  those are treated as the internet, so they need the knock and can't pair.
* The router port is open only while DeskLink runs with *Allow access over mobile data* on.
* No accounts, no telemetry, no third-party servers: for mobile data DeskLink talks only to your own router.

## Uninstall

* **PC**: Settings → Apps → Installed apps → *DeskLink Host* → Uninstall. Alternatively, run `DeskLinkHost.exe --uninstall`.
* **Phone**: uninstall it like any other app.

## Status of testing

These were verified on this PC (NVIDIA RTX 3060, Windows 11):
* screen capture and NVENC H.264;
* input injection: pixel-exact mouse, keys, and Unicode text;
* the full protocol against two independent clients: pairing, auth, streaming, busy/status, bad tokens, pause/resume,
  and 5 MB file transfers in both directions;
* the PC-side windows;
* memory use: about 67 MB while streaming 1080p, about 40 MB idle.

The phone app has been used on a Samsung phone. Version 1.2 went back to 1.0's zoom and pan (1.1's smoothing was
reverted after trying it on the phone) and kept 1.1's bottom buttons. Version 1.3 keeps the pointer the same size at
every zoom level, and its glide uses Android's own fling physics. Version 1.4 fixes zooming and panning while the PC
screen is still: until then the picture redrew only when something on the PC changed, so a pinch could show nothing
and then jump. Version 1.5 gives two-finger scrolling the same momentum as a flung list. Version 1.6 fixes pasting on
the PC something copied on the phone: until then, connecting replaced the phone's copy with the PC's clipboard before
the phone could send it. Version 1.7 replaces the scrolling shortcut bar with four key groups, so dragging on it no
longer presses keys, and reopens the keyboard when you come back to the app. Version 1.8 adds Gaming mode, with named
profiles. Version 1.9 keeps the top bar on screen until you hide it, adds a Gaming mode button to it, and adds L3 and
R3 to the gamepad. Version 2.0 (PC and phone) adds mobile data without Tailscale and the optional fingerprint lock. It
also puts Gaming mode after the touch modes. Its router and knock code was tested on this PC against a simulated
router and simulated internet connections. On the first real try over mobile data, the phone couldn't reach the PC.
Version 2.1 (phone only) puts Gaming mode on the same mode button as Trackpad and Direct touch and adds pull down to
refresh to the PC list. It also lets another finger carry on a drag, which until then turned into a pinch zoom. On mobile
data, its *Can't reach* screen now says why. With 2.1, mobile data works on the real router and 4G.
Version 2.2 (phone only) adds the Settings page and leaves only actions in ⋮ (send and get files were in both places).
It lowers the default pointer speed to 3 and shows a ring at the pointer when touch and hold takes. In Gaming mode the
names on the controls fade after 5 seconds by default, and the face buttons can be colored.
Version 2.3 (phone) and 2.1 (PC) replace the D-pad with a DualShock-style analog stick by default; *Pad type: Digital*
brings the D-pad back. In a game that hides the pointer, the empty space turns the camera with real mouse movement. The
PC's new relative mouse move was tested on this PC over 127.0.0.1, with a test build that logs input instead of
injecting it. 2.3 was used on the phone in a third-person game: the stick worked, with a slight zig-zag between
directions.
Version 2.4 (phone only) replaces every stock Android menu and dialog with DeskLink's own. It adds the profiles page
and the controller-style binding editor, the PlayStation icons (outline or filled), and the hold-only option for
Ctrl/Shift/Alt/Win. Predictive text is on by default, Home and End are off the shortcut bar, and the stick taps
faster, so the zig-zag is smaller. 2.4 was used on the phone.
Version 2.5 (phone only) adds *Glide*, *Line thickness* (the stick's ring now matches the buttons' outlines),
*Opacity*, *Stick look* and *Arrow color*, and turns *Sync clipboard* on for everyone once. The thinning was previewed
on this PC on the real icons at the phone's scale.
Version 2.6 (phone) makes *Ring and ball* the default stick look and white the default (and first) arrow color.
Version 2.7 (phone) drops the filled button style: the buttons are always outlines.
Version 2.8 (phone): Win no longer stays pressed after a tap, and the profiles list is a card without a top bar (its + was the same as *New profile*).
Version 2.2 (PC) fixes *Get file from PC* on an installed DeskLink. The file picker opens as the signed-in user, but it
used to get the service's environment (SYSTEM's profile). Windows then said "...\config\systemprofile\Desktop is
unavailable". The picker now gets the user's own environment and starts in the user's folder. The service-only
picker path couldn't be run on this PC without installing the update; the rest of the PC side was rechecked on
127.0.0.1. Versions 2.6 and 2.2 haven't been tried on the phone yet.
Version 2.9 (phone) and 2.3 (PC) add *All screens* and *Next screen* to the top bar and move sending and getting files
into ⋮. The PC duplicates every screen and copies each one into its place in a single picture: on the graphics card
when the screens share it, through the CPU for a screen on another card or a turned (portrait) one. Each screen stays
as sharp as it is alone, up to a 3840×2160 picture and within what the phone's decoder takes. If one picture of every
screen can't be made, the PC tries a smaller one, then shows the main screen. This PC has one screen, so a test build
showed it again as pretend screens: as it is, upside down, and standing (turned 90°). Each pretend screen matched
the real one, and the space between the screens was black. The protocol (all screens, the phone's decoder limit,
switching to one screen and back, older phones) was tested over 127.0.0.1. Not yet tried with two real monitors or on
the phone.
Version 2.9.1 (phone) redraws the *All screens* icon at the size of the other screen icons (it was bigger).
Version 2.4 (PC): a 100.x address counts as home only when the connection comes in through this PC's own Tailscale
address. Until then any 100.x address did, and some internet companies give their customers those (CGNAT). Now
those connections need the knock like any other from the internet, and the PC doesn't answer their search for PCs.
Checked with 15 address cases (Tailscale ones with a stand-in address, since this PC has no Tailscale) and, over
127.0.0.1, pairing and sessions from home plus every knock check from the internet.
Version 2.9.2 (phone) draws the mode button's icon (mouse, hand or gamepad) at 20 dp: as solid shapes they looked
bigger than the outline icons beside them. The phone pictures above come from a unit test that draws the app's real
screens with Robolectric (only in the tests, not in the app), with nothing connecting anywhere.
Version 2.5 (PC) refuses pairing from the router's own address. Some routers pass connections from the internet on to
the PC under their own address, which counts as home; during the 10 minutes pairing is open, a stranger's request
could have shown up on the PC (it still needed your click). Checked with 5 router cases and, over 127.0.0.1 with the
test PC treating 127.0.0.1 as its router, a refused pairing request; pairing from home and every knock check still pass.
Version 2.6 (PC) shows a virtual screen while the PC's monitor is off (*With the PC's monitor off*, above), made by
Parsec's virtual display driver 0.45. Checked on this PC, whose one monitor is on DisplayPort, with the driver
installed. With the monitor really switched off, Windows had no monitor at all, but it kept the monitor's screen on
the desktop as the main one, calling it available. Nothing was drawn to it: the earlier version got not one frame in
two minutes, which is why the phone waited for the screen forever. DeskLink now leaves such a screen out (no monitor
is behind it) and puts in the virtual screen. Windows moved the desktop onto it at 0,0, and the picture came 0.7 s
after the stream started: 3,200 frames in 150 s, with the PC's windows on it. The same worked when the left-behind
screen was the virtual one's. With the monitor on, the virtual screen was on the desktop within a second, at
1920×1080 and 60 Hz, and the pings kept it. It went 2.3 s after the real monitor counted as on, and 30 s after the
last stream ended. With DeskLink closed, the driver removed it 1.2 s later. A test build that leaves the real monitor
out streamed the virtual screen over 127.0.0.1, and every protocol check passed. The phone first sees *The PC's
monitor is off. Starting a virtual screen…*, then the picture. That test also showed a fault in the PC-side test
client: a wait that timed out could swallow the next message, so a picture that took a moment to start broke the
rest of the test. From the phone, through the installed service, a monitor switched off mid-stream was noticed within
2 s and the virtual screen was streamed 0.7 s later; switched back on, the picture moved back to the monitor and the
virtual screen went 2 s later. In between, though, the driver took the virtual screen away after 2–3 s and DeskLink
didn't notice, so every reconnect said *the virtual screen didn't start*. Most likely the pings stalled: the check for a
monitor being back on ran between them and can wait on Windows while it rearranges the screens, and the driver removes
its screens about a second after the last ping. The pings now have a thread of their own (at most 266 ms apart through
the tests' screen changes), and a screen the driver takes away is replaced: taken away on purpose mid-stream, the
phone was told *Starting a virtual screen…* at once and the picture was back 4.7 s later. With that build installed as
the service, from the phone with the monitor switched off, the virtual screen came in and stayed the whole 18 s until
the monitor was switched back on, and the phone showed the PC's windows on it; it went 2 s after the monitor came back.
Version 2.9.3 (phone) adds Settings → Picture → *Short notes*, on by default. Turned off, the notes after switching
the touch mode or the screen, or pinning the shortcut bar, don't show. Built; not yet tried on the phone.
Version 2.9.4 (phone) fixes predictive text typing a word twice: with Samsung's keyboard, "program." and then "e" gave
"program.program.e" on the PC. A letter right after "word." makes the keyboard go back over "word." as one word with
the letter; the app kept no text, refused that, and typed the whole word again. It now keeps the text it typed since
the PC's caret last moved, so going back over it costs only the keystrokes that differ. Checked with a unit test that
plays keyboards' calls into the app's real keyboard code (Robolectric): Samsung's going back after "word.", Gboard's
Backspace into a word, autocorrect, an emoji, and a click, Enter or a long text in between. On the phone, "program.exe"
now comes out right.
Version 2.9.5 (phone) adds a Space key to the shortcut bar's Esc Tab group (Esc, Tab, Space, Del). It's the real Space
key: the phone keyboard's space reaches the PC as typed text, which games, video players and buttons don't take as a
Space press, and with predictive text it may pick a suggestion first. The shortcut bar's button now shows or hides the
bar: off, the bar no longer comes up with the keyboard (the two corner buttons stay). The button is on by default, so a
new install shows the bar, keyboard open or not. Checked with unit tests (a tap on Space is one Space press, a hold
repeats it and lets go; the group holds the four keys) and a picture of the bar drawn by the app's code. Not yet tried
on the phone.
Version 2.7 (PC) and 2.10 (phone) bring the PC's sound to the phone (*Sound*, above): what the default output plays,
taken by WASAPI loopback and made AAC-LC by Windows' own encoder, decoded on the phone by Android's. On this PC (a USB
sound card as the default output) a self-test played a quiet 1 kHz tone through the speakers while DeskLink took the
sound: 168 AAC frames at 128 kbps for the 3.2 s tone, none before it, and nothing more 0.5 s after it ended. Windows'
AAC decoder read the tone back 72 dB above the frequencies around it, at the level it was played. Over 127.0.0.1 the
PC offers sound and, asked for it, says AAC-LC 48 kHz stereo; every other protocol check still passes. On the phone,
through the installed service, the sound plays. The first try was silent, and the new counters showed why: the PC sent
2,296 frames in a minute (the service takes the sound as well as a user does), and the phone got and decoded every one,
but Android starts a streaming audio output only once its whole buffer is full, and DeskLink kept it under that to
stay near live. The output now starts at 60 ms (Android 12+; older phones use a buffer small enough to fill), and a
note says so if one ever takes sound without playing it. The PC logs a line a minute while it takes sound (packets
from Windows, those marked silent, frames sent), and the phone's stats show the frames it got and decoded. Version
2.10 also stops a second copy of a file sent from the PC being named "name.apk (1)": Windows has no type for .apk, so
the PC sends a generic one, and Android, finding it doesn't match the name, kept the whole name as the base. The phone
now gives Android the type it knows for the name's extension, and copies are "name (1).apk".
Version 2.8 (PC) and 2.11 (phone) add screenshots (*Screenshot*, above). The PC copies the picture its capture already
holds, before it's made smaller for the video, and Windows Imaging Component makes it a PNG; it travels like a file
from the PC, marked as a screenshot, and the phone saves it with the pictures. Over 127.0.0.1 the PC answered with
"Screenshot 2026-11-11 001844.png", a 1920×1080 PNG of the screen shown (145 KB), the right colors and nothing
missing: the copy took under a millisecond, the PNG 31 ms. Every other protocol check still passes (20 now). On the
phone, unit tests check where it goes (`Pictures/DeskLink`, as a PNG, through Android's media store) and that other
files still go to `Download/DeskLink`, and the README's pictures, redrawn by the app's code, show the camera. Not yet
tried on the phone.
Version 2.9 (PC) and 2.12 (phone) end a wait for the screen that didn't end. On 2026-11-14 the phone stayed on *Waiting
for the screen…* from 10:51 to 11:08: through five reconnects on the virtual screen, and after the monitor was switched
back on. The PC's log showed its capture running and the phone acknowledging the frames as they came (the bitrate rose
from 8 to 20 Mbps, which takes acknowledged frames). The phone's stats, then drawn under the waiting screen, showed 17.8
Mbps coming in, 0 frames a second shown, and its hardware decoder (OMX.qcom.video.decoder.avc) running. The app had no
way out: it waited for a picture from that decoder for as long as frames came. The next session, at 11:10, showed the
picture at 40 fps with the same decoder. The phone now gives up on a decoder that shows no picture 4 s after a keyframe
went in, that is stuck 4 s in one call, or when none would start for 4 s, and tries the next one: every H.264 decoder
the phone lists, hardware first, its software decoder last. The one given up on is tried last for 10 minutes. A decoder
now lets go of the picture's surface before the surface goes, and the next one waits for that (1.5 s at most, then it
draws on a new surface). What the decoders do goes to the PC's log as `phone:` lines (a new message, CLIENT_LOG; older
PCs ignore it), and the stats are drawn over the waiting screen. Checked with unit tests (when a decoder is given up on;
which decoder comes next, with OMX names as aliases of the Codec2 ones) and, over 127.0.0.1, a line from the test
client written to the PC's log; every protocol check passes (21 now). Switching decoders hasn't been seen on a phone:
what happened on 11-14 can't be made to happen on purpose.
Version 2.10 (PC) and 2.13 (phone) paste what the phone's keyboard pastes. On 2026-11-14 a paste on the phone into a
chat on the PC sent the message by itself, without the text's first words. The phone sent a paste from its keyboard as
typed text, and the PC types a line break as Enter, which sends a chat message. How that text was pasted, whether it
had a line break, and why its first words were missing aren't known. The phone now sends a paste as one (a new message, PASTE): with the
clipboard shared, PC 2.10 puts the text on its clipboard and presses Ctrl+V once it's there, in its place among the keys
around it, so the app gets the whole text at once rather than a quick run of keys. Otherwise the text is typed, each line
break as Shift+Enter. Checked with unit tests (a line and its line break, two lines, the clipboard's text, a word
corrected together with Enter still pressing Enter, text sent as key events), a self-test on the PC (the text on the
clipboard before Ctrl+V, which comes between a Backspace and a letter; the keys recorded, not injected; the clipboard's
own text put back), and over 127.0.0.1 a paste the PC typed without a clipboard, Shift+Enter between its lines (23
checks, all passing). Not yet tried on the phone.
Version 2.11 (PC) and 2.14 (phone) fix three more paste faults. On 2026-11-22 a right-click paste from
the phone was reported to still press Enter, while the paste shortcut worked. What the phone sent that time isn't known.
Three faults were reproduced: text with line breaks sent as typed text (phones before 2.13) pressed Enter, so did a paste
handed over in pieces, and with a right-click menu open a paste was lost, or typed text went into the menu. The phone
now joins what the keyboard puts in within 80 ms of each other, the PC takes typed text with line breaks inside it as a
paste, and it closes a right-click menu before text put in at once. A paste right behind another is typed, so it doesn't
replace the first on the clipboard. Checked with unit tests (12 new), the app's session screen feeding the real host and
a stand-in chat box in Electron (in a window station of its own; input played as window messages, not injected), a
classic Windows menu, and over 127.0.0.1 (24 checks, all passing). Later that day, with both installed, a paste of
several lines from the phone was reported to paste fine; how it was sent isn't known either.
Version 2.15 (phone) drops the messages that only explained or suggested something: the line about mobile data after
connecting (*Mobile data: ready*, *Away from home this PC can only work over IPv6*…), the tip under the list of PCs,
*No sound* when the PC has no sound output, the note on the software decoder (it said to close DeskLink from Recent
apps) and the waiting screen's *Trying another one…*. Sound failures go to the PC's log instead, and the *Can't reach*
screen no longer mentions IPv6. Instead of asking for the app to be closed, the phone tries a faster decoder again by
itself (see *If the picture doesn't come*). Checked with unit tests (3 new: how long a decoder rests, when the session
switches back, the 2 s it then has). Not yet tried on the phone.
Version 2.16 (phone) adds ⋮ → *Send clipboard*: the text on the phone's clipboard goes to the PC's clipboard when it's
tapped, whatever the sync did with it. The PC is unchanged. It takes a clipboard only while the two are shared (the
same code since the first version kept here, PC 2.3), so with *Sync clipboard* off the phone turns the sharing on for
that one message and off again. Checked with unit tests (11 new) and with the app's session screen, run on this PC
with Robolectric, sending to a test build of the PC's current code over 127.0.0.1. That PC ran in a window station of
its own (`host/tools/StationRun.cs`), which gives it a clipboard apart from this desktop's; the test read and changed
that clipboard. With the sync off, a copy on the phone stayed there, and the PC left a clipboard sent to it as it was;
the button sent it, the PC's clipboard then held it with Windows' line breaks, and a copy made on the PC afterwards
didn't come to the phone. With the sync on,
the button sent again a copy the PC no longer held, and text that had come from the PC. A copy marked private went
only with the button. With nothing on the phone's clipboard nothing was sent, and the note said so. Not yet tried on
the phone.
Version 2.17 (phone) and 2.12 (PC) add Settings → *Back up photos and videos* and Settings → *Stay connected in the
background* (see **Files** above). Sending all the photos with *Send files to PC* would have meant picking each one by
hand, it stopped a minute after leaving the app, a dropped connection lost the file being sent and the share screen's
*Retry* sent every file again, the PC saved them all loose in `Downloads\DeskLink` with the day of the copy as their
date, and showed a notice per file. The backup has its own connection beside the session (new: `AUTH`'s SIDE flag),
asks the PC what it has (`BACKUP_CHECK`), sends the rest with their folder and date (`FILE_BEGIN` of kind 2), and the
PC keeps a cut-off file's part to go on from. *Stay connected* keeps the session in a foreground service, and the
PC keeps sending its sound without the picture (`STREAM_PAUSE` with KEEP_SOUND). See [PROTOCOL.md](PROTOCOL.md).
Checked on this PC, over 127.0.0.1, with a test build of the PC's code:
* the test client (`host/tools/testclient.mjs`): a side connection beside the remote session; the check of 3 new files;
  a photo saved in its folder with the phone's date; a video cut off after 1.5 MB going on from its part and arriving
  whole; folders inside folders and a name with ñ; another file of the same name kept as `IMG_0001 (1).jpg` and found
  by the next check; a key sent on the side connection left alone; the backup's end in the PC's log; a newer side
  connection replacing the older one; a second phone's side connection let in while the first controls the PC; and
  with a quiet tone playing on this PC, 85 to 89 sound frames in 1.5 s while paused with KEEP_SOUND and none after a
  plain pause. All the earlier checks still pass.
* the phone's backup code from a desktop client (`CliClient backup`): 15 files (84.6 MB) in nested folders arrived
  byte for byte with their dates; stopped 40 MB in, the PC kept a 12.1 MB part of the 60 MB video, and the next run
  sent the 3 files left (48 MB), the video from its part; a third run sent nothing.
* the app's own code, run with Robolectric (`BackupAndStayLiveTest`): the backup service sent 3 files, which arrived
  byte for byte with their dates, its notification said *Backup done*, and a second backup sent nothing; a backup
  stopped part way said *Backup stopped* with *Continue*, the PC kept a part, and continuing sent exactly the rest;
  with *Stay connected* on, the session screen sent to the background started the service, the PC kept the sound
  going, about 475 KB of it reached the phone's (stand-in) speaker in 2.5 s, and 70 s later (the app's clock) it was
  still connected; with it off, the connection closed after a minute as before. Unit tests (4 new) for the folders a
  backup uses. Not yet tried on the phone.
2.17 also fixes *Open* on a file from the PC when it's an APK: DeskLink didn't declare the permission to hand APKs to
Android's installer, and the installer then closes at once without showing anything (Android's own code,
`InstallStart.java` in AOSP, read on 2026-11-28). When no app opens a file, the note now says so; before, a short
message showed only its name. Checked with unit tests (3 new): *Open* hands an APK and a photo to Android with the
right type and leave to read them, and the note when nothing opens it. Not yet tried on the phone.
Version 2.13 (PC only) keeps the router's port forwarding up. A PC that shares its router with another DeskLink PC
could rarely be reached over mobile data. Its log, which covers at least 32 days: after DeskLink started or the PC woke
up, the first try often found no router, and DeskLink then waited 30 minutes before trying again; many times it never
got the forwarding before the next restart. When it got one, its outside port changed between 47810, 48817, 49817 and
50817, and a phone hears of a new port only from the PC, once connected to it (at home, for instance). The router's
UPnP answered at 10 different addresses.
In 2.13:
* every 2 minutes the PC asks the router whether it still forwards the port (a question that changes nothing), and
  asks for the forwarding again at once when it doesn't; when the router doesn't answer at its old address, it is
  looked for again;
* after a failure it tries again in 15 s, 30 s, 1 minute, then every 2 minutes (every 5 after half an hour), instead
  of every 30 minutes; and a few seconds after the PC wakes up or its network changes;
* the search for the router goes out through each network adapter that leads to a router, and straight to the router
  too; when nothing answers, the PC asks at the address where it found the router last time;
* the PC keeps the outside port it got (`remote_port` in its config) and asks for it first, so that each of two PCs
  behind one router keeps its own. Its forwardings carry its name (`DeskLink` and the start of its ID), so it replaces
  its own forwarding from an address it had before; where the router answers 718 instead of renewing the PC's own
  forwarding, it takes it down and adds it again, before its hour runs out;
* a port the router gave to someone else is left alone, also when DeskLink exits; the log says why a forwarding
  failed (no router, refused, every port taken and by whom, the router moved), once and not at every try.
Checked on this PC:
* against a fake router on 127.0.0.1 (`host/tools/remotetest.mjs`, 34 checks, run 60 times faster than DeskLink):
  after the router restarted (forwardings gone, its UPnP at another address) and after it forgot the forwarding, the
  forwarding was back in 2.0 minutes at DeskLink's pace; with the router away for 9 minutes, the PC said so in its log
  and to phones, and had the forwarding back within 0.4 minutes after the router returned; with the router refusing,
  it kept asking every few seconds, logged the refusal once, and had the forwarding 1.8 minutes after the router took
  it again (two runs). With 47910 taken by another PC, it took 48917, kept it in its config, told phones `…:48917`, and after a
  restart of the router asked for 48917 again and never for the free 47910. Its own forwarding from another address
  was replaced; with every port taken, the log said by whom; on a router that answers 718, the renewal took the
  forwarding down and added it again; a network change (simulated) made it look for the router again; on exit the
  forwarding was taken off the router.
* on the real router, with only questions that change nothing (`--test-find-router`): the search through this PC's
  adapter found it; it doesn't answer a search sent straight to it; its description answered at the address where it
  was found. Nothing was added to the router.

* DeskLink TV 1.0, on this PC only: its input (a mouse and a touchpad, a keyboard, the remote; 19 unit tests) and
  its screens, drawn by its own code at a TV's size.

Version 2.18 (phone), 1.1 (TV) and 2.14 (PC) follow the first tries of DeskLink TV 1.0, on two TVs on 2026-12-18.
* **The sound on an Android 11 TV.** The PC's log of that evening: the TV that paired as *Hisense MotorolaTV
  (Android 11)* said twice that its audio output "takes the sound but doesn't play it"; the one that paired as *Google
  Chromecast (Android 14)* didn't. In Android 11's own code (AOSP, tag android-11.0.0_r48, read on 2026-12-19), an
  app's streaming track starts once it holds as much as its buffer size (`Track::isReady`; `createTrack_l` passes
  SIZE_MAX as the frames it needs to be ready); from Android 12 (android-12.0.0_r34), once it holds its start
  threshold, when that's smaller. Phone 2.17 and TV 1.0 set the track's buffer size to 160 ms, started it with 60 ms
  in it, and from then on wrote to it only while less than 140 ms was waiting. Now, before each start, the track's
  buffer size is set to the wait (150 ms at first). Before Android 12 the track is then filled to the buffer size it
  reports back; from Android 12 it's filled to the wait, and its start threshold is set to that. The track's buffer is
  300 ms (it was 250 ms; both unless Android's minimum is more), so an output that doesn't take a smaller buffer size
  starts once that's full.
* **The music cutting off.** What cut it isn't known: 2.17 wrote nothing to the PC's log about gaps in its sound. It
  played once 60 ms was waiting (from Android 12) and dropped what came while 140 ms was waiting. Now the sound waits
  as *Sound* in section 3 says. While a session is on screen, the app holds Android's Wi-Fi lock for low latency (from
  Android 10; for high performance before). Once a minute while sound comes, the phone and the TV write a line to the
  PC's log: how many frames came, how many were held up on the way and the longest hold-up, how often the sound ran
  out because of one, how much was skipped, the output's underruns, and how long the sound waits.
* **A keyboard's keys on the TV.** 1.1 takes them before the TV's on-screen keyboard sees them, and holds each one
  down on the PC as long as it's held. 1.0 sent them through the view the on-screen keyboard types into, as the phone
  app does.
* **Games with a remote that has only arrows, OK and Back:** *Game controls* in the TV's bar, and the TV's own
  *Settings* (pointer speed, momentum, what each button does in a game, camera speed; section 5). The bar has the PC's
  name on a line of its own above the buttons, and a button filled with blue has a white focus ring.
* **Taking over.** A phone or TV turned away because another device is using the PC is told which one, and can take
  the PC (*Take over*). The one that loses it says who took it and doesn't reconnect by itself, also when it was in the
  background with *Stay connected in the background*. It needs PC 2.14: the PC names the device in its busy answer,
  takes `AUTH`'s new TAKEOVER flag, and tells the device it ends who took over. See [PROTOCOL.md](PROTOCOL.md).

Checked on this PC:
* the sound, with a pretend PC, network and output that starts as Android 11's or Android 12's does (`PlayoutTest`,
  11 tests): it started within 210 ms of the first frame (within 360 ms on an output that doesn't take a smaller
  buffer size) and didn't run out in a 3 s run; a 110 ms hold-up didn't cut it; a 400 ms one cut it once, and the
  same again didn't; a PC clock 2% fast was skipped, not piled up, over 30 s; after 3 minutes with nothing held up,
  the wait came down by a quarter when the PC went quiet, not while it played; an output that never plays got a new
  track. The app's own player, with a stand-in decoder and Robolectric's sound output (which keeps its buffer size),
  played what it was given (`AudioPlayerTest`).
* the TV's input (`TvInputTest`, 30 tests, 11 new): a key held on the keyboard is held on the PC, a keyboard's keys
  are taken before the on-screen keyboard sees them, punctuation is typed as printed on the key, pointer speed,
  momentum, the arrows turning a game's camera, the game controls' keys and turns (two buttons on one key, switched
  off while held).
* taking over, with the test client (`host/tools/testclient.mjs`, now 41 checks: the device turned away is told who
  has the PC and that it can be taken; taking it; the other told who took it), and with the phone app's own session
  screen against a test build of PC 2.14 over 127.0.0.1, with a second paired device standing in for a TV
  (`TakeOverLiveTest`, 2 tests): the busy screen named the TV and offered *Take over*; the phone took the PC, and the
  TV was told the phone took it; the TV took it back, the phone said *Living room TV took over this PC* and didn't
  reconnect in 4 s; a plain reconnect was turned away, and *Take over* took it again. With *Stay connected* on and
  the app in the background, a take-over ended the session and its background service with no reconnect, and back in
  front the screen said who took it.
* the TV's new screens, drawn by its own code at a TV's size (above).

Not yet verified:
* the installed-service features (lock screen, UAC, Ctrl+Alt+Del);
* a long session on the virtual screen from the phone, and a virtual screen taken away while it's the only screen
  (the monitor really off) (2.6);
* 2.9.4's predictive text beyond "program.exe" (other words, other keyboards such as Gboard);
* 2.9.5 on the phone: the Space key, and the bar hidden with the keyboard open;
* the PC's sound on the phone (2.7 / 2.10): how far behind the picture it is, over mobile data, and a monitor with the
  only speakers switched off;
* screenshots on the phone (2.8 / 2.11): the camera, the picture in the gallery, all screens, a monitor turned to
  portrait, and the lock screen with the installed service;
* 2.12 on the phone: the picture as before, the stats over the waiting screen, the decoder's `phone:` lines in the PC's
  log (2.9), and a decoder given up on (seen once, on 2026-11-14).
* 2.13 on the phone: a paste from the keyboard into a chat on the PC (2.10), with *Clipboard* on and off, and with an
  older PC.
* 2.14 / PC 2.11: a paste of several lines from Samsung's keyboard into a real chat, with and without a right click
  first; closing a menu with the installed service, and menus Windows doesn't report (Windows 11's File Explorer, say).
* 2.15 on the phone: going back to the faster decoder by itself, in the middle of a session and when coming back to
  the app.
* 2.16 on the phone: ⋮ → *Send clipboard* with *Sync clipboard* on and off, to the installed PC; its note next to the
  message Android 12 and later may show when an app reads the clipboard.
* 2.17 on the phone: *Open* on an APK from the PC (Android's question the first time, then the install), and on
  other kinds of files;
* 2.17 on the phone: the backup of a real phone's photos and videos (Android's permission questions, the media store's
  folders, a backup of several GB, the screen off, Wi-Fi and mobile data in turn, how fast it goes over Wi-Fi), and
  *Stay connected* with the phone locked (whether Android lets the service start as DeskLink leaves the screen, and
  the PC's sound on the lock screen for a long time). On the PC: the installed service's backup folder (as the
  signed-in user), and a Pictures folder in OneDrive.
* PC 2.13 on a real router: the forwarding kept over days, with two PCs behind one router; asking at the router's
  address from last time when the search finds nothing (the test build never looks for the real router); whether
  Windows' own signals for waking up and for a network change reach the installed service (the test only simulated
  them); and the PC that couldn't be reached, reached over mobile data.
* DeskLink TV 1.1, phone 2.18 and PC 2.14 on the real devices: the sound on the Android 11 TV; whether the music
  still cuts off (the PC's log now has a line a minute about it); held keys and the on-screen keyboard with the
  Bluetooth keyboard; the game controls in a real game; pointer speed and momentum with a real remote; taking over
  between the phone and a TV through the installed PC.

## Build from source

* PC: `host\build.cmd` (Visual Studio 2022 C++). Details in [host/README.md](host/README.md).
* Phone: `cd android && gradlew :app:assembleRelease` (JDK 17+, Android SDK 35).
* TV: `cd android && gradlew :tv:assembleRelease` (built from the phone app's code plus its own screens in `android/tv`).
* Wire protocol: [PROTOCOL.md](PROTOCOL.md).

## License

MIT: see [LICENSE](LICENSE).

Credits:
* The PlayStation-style button icons come from Kenney's [Input Prompts](https://kenney.nl/assets/input-prompts) pack,
  CC0 (public domain).
* Several of the app's icons (mouse, hand, gamepad, keyboard, menu, settings and others) are based on Google's
  [Material Icons](https://github.com/google/material-design-icons), Apache License 2.0.
