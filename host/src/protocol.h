#pragma once
#include <cstddef>
#include <cstdint>

// See PROTOCOL.md — this file must stay in sync with it.
constexpr uint16_t kDefaultPort = 47810;
constexpr uint16_t kDiscoveryPort = 47811;
constexpr uint8_t kProtocolVersion = 1;

namespace msg {
enum : uint8_t {
  AUTH = 0x01,
  PAIR_REQUEST = 0x02,
  PAIR_REVEAL = 0x03,
  STATUS_QUERY = 0x04,

  STREAM_START = 0x10,
  STREAM_PAUSE = 0x11,
  STREAM_RESUME = 0x12,
  FRAME_ACK = 0x13,
  KEYFRAME_REQUEST = 0x14,
  STREAM_CONFIG = 0x15,
  SET_OPTIONS = 0x16,
  SELECT_MONITOR = 0x17,
  SCREENSHOT = 0x18,  // caps::SCREENSHOT: the picture comes as a file of kind fkind::SCREENSHOT, or SCREENSHOT_FAILED

  MOUSE_MOVE = 0x20,
  MOUSE_BUTTON = 0x21,
  MOUSE_WHEEL = 0x22,
  KEY = 0x23,
  TEXT = 0x24,
  RELEASE_ALL = 0x25,
  ACTION = 0x26,
  MOUSE_REL = 0x27,  // caps::REL_MOUSE: a mouse move by dx/dy counts, like a real mouse (game cameras)
  PASTE = 0x28,      // caps::PASTE: text the phone's keyboard pasted, pasted at the PC's caret (Ctrl+V), not typed

  CLIPBOARD = 0x30,

  FILE_START = 0x40,   // "FILE_BEGIN" in PROTOCOL.md (name clashes with a Windows macro)
  FILE_DATA = 0x41,
  FILE_FINISH = 0x42,  // "FILE_END" in PROTOCOL.md
  FILE_CANCEL = 0x43,
  FILE_PROGRESS = 0x44,
  FILE_DONE = 0x45,
  FILE_REQUEST = 0x46,
  FILE_REQUEST_NONE = 0x47,
  // caps::BACKUP, on a side connection (authflag::SIDE): the phone's photos and videos, kept in folders like its own
  BACKUP_CHECK = 0x48,  // phone -> PC: u32 req u16 n, n x (str folder str name u64 size)
  BACKUP_STATE = 0x49,  // PC -> phone: u32 req u16 n, n x u64 have (size: it's here; less: a part to go on from)
  BACKUP_END = 0x4A,    // phone -> PC: u32 files u64 bytes u32 failed (one notice on the PC instead of one per file)

  PING = 0x50,
  PONG = 0x51,
  NOTICE = 0x52,
  CLIENT_LOG = 0x53,  // phone -> PC: a line for this log (what the phone's video decoder did), English UTF-8
  BYE = 0x5F,

  AUTH_RESULT = 0x80,
  PAIR_CHALLENGE = 0x81,
  PAIR_RESULT = 0x82,
  HOST_INFO = 0x83,
  STATUS_RESULT = 0x84,

  VIDEO_FORMAT = 0x90,
  VIDEO_FRAME = 0x91,
  CURSOR_SHAPE = 0x92,
  CURSOR_STATE = 0x93,
  HOST_STATUS = 0x94,
  AUDIO_FORMAT = 0x95,  // caps::AUDIO: the PC's sound, as asked for with sflag::AUDIO
  AUDIO_DATA = 0x96,
  SCREENSHOT_FAILED = 0x97,  // u8 shotfail::*, str detail
};
}  // namespace msg

// STREAM_START / SET_OPTIONS flags
namespace sflag {
enum : uint8_t { CLIPBOARD = 1, AUDIO = 2 };
}

// FILE_BEGIN's last byte (sent only when not FILE): what the file is. BACKUP (phone -> PC, side connection only) is
// followed by str folder, u64 modifiedMs (unix ms, 0: not known), u64 offset (the data starts there)
namespace fkind {
enum : uint8_t { FILE = 0, SCREENSHOT = 1, BACKUP = 2 };
}

// AUTH's optional last byte
namespace authflag {
// SIDE: a side connection, for a backup: it neither replaces the phone's remote session nor is replaced by it, nobody
// is told the PC is in use, and only file messages count on it.
// TAKEOVER (host 2.14+): the device takes the PC over from the one controlling it, instead of being turned away with
// BUSY; that one's session ends with BYE 2.
enum : uint8_t { SIDE = 1, TAKEOVER = 2 };
}

// AUTH_RESULT BUSY's end, after its message (host 2.14+): u8 flags str device (the one controlling the PC)
namespace busyflag {
enum : uint8_t { TAKEOVER = 1 };  // an AUTH with authflag::TAKEOVER takes the PC over
}

// STREAM_PAUSE's optional byte (caps::SOUND_PAUSED)
namespace pauseflag {
enum : uint8_t { KEEP_SOUND = 1 };  // the picture stops, the sound goes on (the phone is locked, playing it)
}

// SCREENSHOT_FAILED reasons
namespace shotfail {
enum : uint8_t { NOT_NOW = 1, FAILURE = 2 };  // nothing to take right now (no stream, no screen, locked) / it went wrong
}

// AUDIO_FORMAT codec
namespace acodec {
enum : uint8_t { NONE = 0, AAC_LC = 1 };  // NONE: the PC has no sound output right now
}

namespace st {
enum : uint8_t { OK = 0, UNKNOWN_DEVICE = 1, BAD_TOKEN = 2, BUSY = 3, PAIRING_CLOSED = 4, DENIED = 5, RATE_LIMITED = 6, VERSION = 7, TIMEOUT = 8 };
}

// BYE: u8 reason str message, then (host 2.14) for REPLACED by another device: str device (the one that took over)
namespace bye {
enum : uint8_t { NORMAL = 0, STOPPED_ON_PC = 1, REPLACED = 2, HOST_EXIT = 3, PROTOCOL = 4, TIMEOUT = 5 };
}

namespace caps {
// KNOCK: connections from the internet must start with a knock (PROTOCOL.md §2), and HOST_INFO ends with the
// mobile-data flags. REL_MOUSE: MOUSE_REL is understood. ALL_SCREENS: monitor kMonitorAll shows every screen at once.
// AUDIO: the PC's sound comes with the stream when the phone asks for it (sflag::AUDIO). SCREENSHOT: msg::SCREENSHOT
// is understood. PASTE: msg::PASTE is understood. SOUND_PAUSED: STREAM_PAUSE may keep the sound (pauseflag).
// BACKUP: side connections (authflag::SIDE), BACKUP_CHECK / BACKUP_END and backup files (fkind::BACKUP).
// TAKEOVER: an AUTH may take the PC over from the device controlling it (authflag::TAKEOVER).
enum : uint32_t {
  CTRL_ALT_DEL = 1, FILES = 2, CLIPBOARD = 4, SERVICE_MODE = 8, KNOCK = 16, REL_MOUSE = 32, ALL_SCREENS = 64, AUDIO = 128,
  SCREENSHOT = 256, PASTE = 512, SOUND_PAUSED = 1024, BACKUP = 2048, TAKEOVER = 4096
};
}

// STREAM_START / SELECT_MONITOR / VIDEO_FORMAT monitor values besides an index
constexpr uint8_t kMonitorAll = 0xFE;      // every screen at once, as Windows arranges them (caps::ALL_SCREENS)
constexpr uint8_t kMonitorPrimary = 0xFF;  // the main screen

constexpr size_t kKnockSize = 60;  // "DLKN" u64 unixTime nonce[16] mac[32]

namespace hoststatus {
enum : uint8_t { SECURE_DESKTOP = 1, NO_SIGNAL = 2 };
}

namespace action {
enum : uint8_t { CTRL_ALT_DEL = 1, LOCK_PC = 2, TASK_MANAGER = 3 };
}
