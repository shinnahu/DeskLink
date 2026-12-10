#include "remote.h"

#include "common.h"  // windows.h first: winhttp.h needs it

#include <iphlpapi.h>
#include <mswsock.h>
#include <powrprof.h>
#include <winhttp.h>

#include <algorithm>
#include <chrono>
#include <condition_variable>
#include <cstdarg>
#include <map>
#include <thread>

#include "app.h"
#include "strings.h"

#pragma comment(lib, "winhttp.lib")
#pragma comment(lib, "powrprof.lib")

namespace remote {
namespace {

constexpr int kLeaseSeconds = 3600;

// How often the router is asked, in seconds. Test builds can run all of it 60 times faster (--remote-fast).
constexpr int kCheckEvery = 2 * 60;   // is the forwarding still there? (one question that changes nothing)
constexpr int kRenewEvery = 30 * 60;  // ask for it again: its lease is an hour
constexpr int kSettle = 5;            // after the PC wakes up or its network changes, before looking for the router
int g_speed = 1;

uint64_t Ms(int seconds) { return (uint64_t)seconds * 1000 / (uint64_t)g_speed; }

// After a failure: 15 s, 30 s, 1 min, then every 2 minutes; after half an hour of that, every 5 minutes.
int RetryAfter(int failures) {
  if (failures <= 1) return 15;
  if (failures == 2) return 30;
  if (failures == 3) return 60;
  return failures <= 18 ? 120 : 300;
}

// ---------------------------------------------------------------- small string helpers
std::string Sf(const char* fmt, ...) {
  char buf[1024];
  va_list ap;
  va_start(ap, fmt);
  vsnprintf(buf, sizeof(buf), fmt, ap);
  va_end(ap);
  return buf;
}

std::string Trim(const std::string& s) {
  size_t a = s.find_first_not_of(" \t\r\n"), b = s.find_last_not_of(" \t\r\n");
  return a == std::string::npos ? "" : s.substr(a, b - a + 1);
}

std::string Lower(std::string s) {
  for (auto& c : s) c = (char)tolower((unsigned char)c);
  return s;
}

std::string XmlUnescape(std::string s) {
  static const std::pair<const char*, const char*> kEnt[] = {
      {"&lt;", "<"}, {"&gt;", ">"}, {"&quot;", "\""}, {"&apos;", "'"}, {"&amp;", "&"}};  // &amp; last
  for (auto& e : kEnt) {
    size_t p = 0, n = strlen(e.first), m = strlen(e.second);
    while ((p = s.find(e.first, p)) != std::string::npos) {
      s.replace(p, n, e.second);
      p += m;
    }
  }
  return s;
}

// The text of the first element called `name` (any namespace prefix) at or after `from`; "" if none. Enough for the
// flat elements of UPnP descriptions and SOAP replies.
std::string Tag(const std::string& x, const std::string& name, size_t from = 0) {
  for (size_t p = x.find('<', from); p != std::string::npos; p = x.find('<', p + 1)) {
    if (p + 1 >= x.size()) break;
    char c = x[p + 1];
    if (c == '/' || c == '?' || c == '!') continue;
    size_t e = x.find_first_of(" \t\r\n/>", p + 1);
    if (e == std::string::npos) break;
    std::string tn = x.substr(p + 1, e - p - 1);
    size_t colon = tn.find(':');
    if (colon != std::string::npos) tn = tn.substr(colon + 1);
    if (tn != name) continue;
    size_t gt = x.find('>', e);
    if (gt == std::string::npos) break;
    if (x[gt - 1] == '/') return "";  // <name/>
    size_t close = x.find("</", gt + 1);
    if (close == std::string::npos) break;
    return XmlUnescape(Trim(x.substr(gt + 1, close - gt - 1)));
  }
  return "";
}

// "http://192.168.0.1:5000/rootDesc.xml" -> "http://192.168.0.1:5000"
std::string Origin(const std::string& url) {
  size_t s = url.find("://");
  if (s == std::string::npos) return "";
  size_t p = url.find('/', s + 3);
  return p == std::string::npos ? url : url.substr(0, p);
}

// "http://192.168.0.1:5000/x" -> "192.168.0.1"
std::string HostOf(const std::string& url) {
  std::string o = Origin(url);
  size_t s = o.find("://");
  std::string hp = s == std::string::npos ? o : o.substr(s + 3);
  size_t colon = hp.rfind(':');
  return colon == std::string::npos ? hp : hp.substr(0, colon);
}

std::string Resolve(const std::string& base, const std::string& u) {
  if (u.empty()) return "";
  if (u.rfind("http://", 0) == 0 || u.rfind("https://", 0) == 0) return u;
  std::string b = base;
  while (!b.empty() && b.back() == '/') b.pop_back();
  return u[0] == '/' ? Origin(b) + u : b + "/" + u;
}

// ---------------------------------------------------------------- HTTP to the router (never through a proxy)
// Returns the HTTP status, 0 if the router didn't answer.
int Http(const std::string& url, const wchar_t* method, const std::string& body, const std::string& soapAction,
         std::string& out) {
  out.clear();
  std::wstring w = U2W(url);
  URL_COMPONENTS uc{};
  uc.dwStructSize = sizeof(uc);
  wchar_t host[256] = {}, path[2048] = {}, extra[1024] = {};
  uc.lpszHostName = host;
  uc.dwHostNameLength = 256;
  uc.lpszUrlPath = path;
  uc.dwUrlPathLength = 2048;
  uc.lpszExtraInfo = extra;
  uc.dwExtraInfoLength = 1024;
  if (!WinHttpCrackUrl(w.c_str(), 0, 0, &uc)) return 0;
  HINTERNET ses = WinHttpOpen(L"DeskLink", WINHTTP_ACCESS_TYPE_NO_PROXY, WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, 0);
  if (!ses) return 0;
  auto c1 = MakeScopeExit([&] { WinHttpCloseHandle(ses); });
  WinHttpSetTimeouts(ses, 3000, 3000, 3000, 5000);
  HINTERNET con = WinHttpConnect(ses, host, uc.nPort, 0);
  if (!con) return 0;
  auto c2 = MakeScopeExit([&] { WinHttpCloseHandle(con); });
  std::wstring obj = std::wstring(path) + extra;
  HINTERNET req = WinHttpOpenRequest(con, method, obj.c_str(), nullptr, WINHTTP_NO_REFERER, WINHTTP_DEFAULT_ACCEPT_TYPES,
                                     uc.nScheme == INTERNET_SCHEME_HTTPS ? WINHTTP_FLAG_SECURE : 0);
  if (!req) return 0;
  auto c3 = MakeScopeExit([&] { WinHttpCloseHandle(req); });
  std::wstring hdr;
  if (!soapAction.empty()) hdr = L"Content-Type: text/xml; charset=\"utf-8\"\r\nSOAPAction: \"" + U2W(soapAction) + L"\"\r\n";
  if (!WinHttpSendRequest(req, hdr.empty() ? WINHTTP_NO_ADDITIONAL_HEADERS : hdr.c_str(), hdr.empty() ? 0 : (DWORD)-1L,
                          body.empty() ? WINHTTP_NO_REQUEST_DATA : (LPVOID)body.data(), (DWORD)body.size(),
                          (DWORD)body.size(), 0) ||
      !WinHttpReceiveResponse(req, nullptr)) {
    return 0;
  }
  DWORD code = 0, sz = sizeof(code);
  WinHttpQueryHeaders(req, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, WINHTTP_HEADER_NAME_BY_INDEX, &code, &sz,
                      WINHTTP_NO_HEADER_INDEX);
  for (;;) {
    DWORD avail = 0;
    if (!WinHttpQueryDataAvailable(req, &avail) || avail == 0) break;
    if (out.size() + avail > 512 * 1024) break;  // a router's description is a few KB
    size_t at = out.size();
    out.resize(at + avail);
    DWORD got = 0;
    if (!WinHttpReadData(req, &out[at], avail, &got)) {
      out.resize(at);
      break;
    }
    out.resize(at + got);
  }
  return (int)code;
}

// ---------------------------------------------------------------- UPnP: find the router (SSDP) and its services
struct Net {
  std::string ip;                     // this PC's IPv4 address there
  std::vector<std::string> gateways;  // its routers
};

// This PC's IPv4 networks that lead to a router: adapters that are up and have a default gateway.
std::vector<Net> RouterNets() {
  std::vector<Net> out;
  ULONG size = 16 * 1024;
  std::vector<uint8_t> buf(size);
  auto* aa = (IP_ADAPTER_ADDRESSES*)buf.data();
  ULONG flags = GAA_FLAG_INCLUDE_GATEWAYS | GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
  ULONG r = GetAdaptersAddresses(AF_INET, flags, nullptr, aa, &size);
  if (r == ERROR_BUFFER_OVERFLOW) {
    buf.resize(size);
    aa = (IP_ADAPTER_ADDRESSES*)buf.data();
    r = GetAdaptersAddresses(AF_INET, flags, nullptr, aa, &size);
  }
  if (r != NO_ERROR) return out;
  for (auto* a = aa; a; a = a->Next) {
    if (a->OperStatus != IfOperStatusUp || a->IfType == IF_TYPE_SOFTWARE_LOOPBACK) continue;
    std::vector<std::string> gws;
    for (auto* g = a->FirstGatewayAddress; g; g = g->Next) {
      if (g->Address.lpSockaddr->sa_family != AF_INET) continue;
      auto* sin = (sockaddr_in*)g->Address.lpSockaddr;
      if (sin->sin_addr.s_addr == 0) continue;
      char host[INET_ADDRSTRLEN] = {};
      inet_ntop(AF_INET, &sin->sin_addr, host, sizeof(host));
      gws.push_back(host);
    }
    if (gws.empty()) continue;
    for (auto* u = a->FirstUnicastAddress; u; u = u->Next) {
      if (u->Address.lpSockaddr->sa_family != AF_INET) continue;
      auto* sin = (sockaddr_in*)u->Address.lpSockaddr;
      const uint8_t* b = (const uint8_t*)&sin->sin_addr;
      if (b[0] == 169 && b[1] == 254) continue;  // no address from the network (yet)
      char host[INET_ADDRSTRLEN] = {};
      inet_ntop(AF_INET, &sin->sin_addr, host, sizeof(host));
      out.push_back({host, gws});
    }
  }
  return out;
}

// Asks for the router (SSDP M-SEARCH) on each network that leads to one: by multicast through that network's own
// adapter, and the same question straight to its router, which doesn't depend on the way Windows sends a multicast
// (out of a VPN's or a virtual machine's adapter, say). `searched`: on how many networks. `multicast` false (a
// self-test): only the questions straight to the routers.
std::vector<std::string> DiscoverLocations(int& searched, bool multicast = true) {
  std::vector<std::string> out;
  std::vector<Net> nets = RouterNets();
  struct Sock {
    SOCKET s;
    const Net* net;
  };
  std::vector<Sock> socks;
  auto c = MakeScopeExit([&] {
    for (auto& k : socks) closesocket(k.s);
  });
  DWORD ttl = 2;
  auto open = [&](const char* ip) -> SOCKET {
    SOCKET s = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (s == INVALID_SOCKET) return s;
    sockaddr_in me{};
    me.sin_family = AF_INET;
    if (ip) inet_pton(AF_INET, ip, &me.sin_addr);
    if (bind(s, (sockaddr*)&me, sizeof(me)) != 0) {
      closesocket(s);
      return INVALID_SOCKET;
    }
    if (ip) setsockopt(s, IPPROTO_IP, IP_MULTICAST_IF, (const char*)&me.sin_addr, sizeof(me.sin_addr));
    setsockopt(s, IPPROTO_IP, IP_MULTICAST_TTL, (const char*)&ttl, sizeof(ttl));
    BOOL no = FALSE;  // a router that doesn't listen to direct questions answers "port unreachable": not an error here
    DWORD got = 0;
    WSAIoctl(s, SIO_UDP_CONNRESET, &no, sizeof(no), nullptr, 0, &got, nullptr, nullptr);
    return s;
  };
  for (auto& n : nets) {
    SOCKET s = open(n.ip.c_str());
    if (s != INVALID_SOCKET) socks.push_back({s, &n});
  }
  if (socks.empty() && multicast) {  // no network with a router found: as before, the way Windows picks
    SOCKET s = open(nullptr);
    if (s != INVALID_SOCKET) socks.push_back({s, nullptr});
  }
  searched = (int)socks.size();
  if (socks.empty()) return out;
  static const char* kSt[] = {"urn:schemas-upnp-org:device:InternetGatewayDevice:1",
                              "urn:schemas-upnp-org:device:InternetGatewayDevice:2",
                              "urn:schemas-upnp-org:service:WANIPConnection:1",
                              "urn:schemas-upnp-org:service:WANPPPConnection:1"};
  auto search = [](SOCKET s, const std::string& ip) {
    sockaddr_in to{};
    to.sin_family = AF_INET;
    to.sin_port = htons(1900);
    if (inet_pton(AF_INET, ip.c_str(), &to.sin_addr) != 1) return;
    for (const char* st : kSt) {
      std::string m = "M-SEARCH * HTTP/1.1\r\nHOST: " + ip + ":1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: " + st + "\r\n\r\n";
      sendto(s, m.data(), (int)m.size(), 0, (sockaddr*)&to, sizeof(to));
    }
  };
  for (int round = 0; round < 2; round++) {
    for (auto& k : socks) {
      if (multicast) search(k.s, "239.255.255.250");
      if (k.net)
        for (auto& g : k.net->gateways) search(k.s, g);
    }
  }
  uint64_t end = NowMs() + 2500;
  char buf[2048];
  while (NowMs() < end) {
    fd_set fs;
    FD_ZERO(&fs);
    for (auto& k : socks) FD_SET(k.s, &fs);
    timeval tv{0, 200000};
    if (select(0, &fs, nullptr, nullptr, &tv) <= 0) continue;
    for (auto& k : socks) {
      if (!FD_ISSET(k.s, &fs)) continue;
      int n = recv(k.s, buf, sizeof(buf) - 1, 0);
      if (n <= 0) continue;
      std::string r(buf, (size_t)n);
      std::string low = Lower(r);
      size_t at = low.find("\nlocation:");
      if (at == std::string::npos) continue;
      size_t v = at + 10, e = r.find("\r\n", v);
      std::string loc = Trim(r.substr(v, e == std::string::npos ? std::string::npos : e - v));
      if (loc.rfind("http://", 0) == 0 && std::find(out.begin(), out.end(), loc) == out.end()) out.push_back(loc);
    }
  }
  // first the routers this PC goes out through
  std::stable_partition(out.begin(), out.end(), [&](const std::string& loc) {
    std::string h = HostOf(loc);
    for (auto& n : nets)
      for (auto& g : n.gateways)
        if (g == h) return true;
    return false;
  });
  return out;
}

struct Soap {
  std::string control, type;
};

struct Gateway {
  bool ok = false;
  std::string location;
  std::vector<Soap> wans;  // WANIPConnection / WANPPPConnection services; the first that works is used
  Soap fw;                 // WANIPv6FirewallControl (IGD v2), if the router has it
  std::string localIp;     // this PC's IPv4 address facing the router
};

std::string LocalIpToward(const std::string& host) {
  SOCKET s = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
  if (s == INVALID_SOCKET) return "";
  auto c = MakeScopeExit([&] { closesocket(s); });
  sockaddr_in to{};
  to.sin_family = AF_INET;
  to.sin_port = htons(1900);
  if (inet_pton(AF_INET, host.c_str(), &to.sin_addr) != 1) return "";
  if (connect(s, (sockaddr*)&to, sizeof(to)) != 0) return "";  // UDP: nothing is sent
  sockaddr_in me{};
  int len = sizeof(me);
  if (getsockname(s, (sockaddr*)&me, &len) != 0) return "";
  char out[INET_ADDRSTRLEN] = {};
  inet_ntop(AF_INET, &me.sin_addr, out, sizeof(out));
  return out;
}

bool LoadGateway(const std::string& location, Gateway& gw) {
  std::string desc;
  if (Http(location, L"GET", "", "", desc) != 200 || desc.empty()) return false;
  std::string base = Tag(desc, "URLBase");
  if (base.empty()) base = Origin(location);
  Gateway g;
  g.location = location;
  for (size_t p = desc.find("<service"); p != std::string::npos; p = desc.find("<service", p + 1)) {
    char after = p + 8 < desc.size() ? desc[p + 8] : 0;
    if (after != '>' && after != ' ') continue;  // <serviceType>, <serviceList>, <serviceId>
    size_t e = desc.find("</service>", p);
    if (e == std::string::npos) break;
    std::string blk = desc.substr(p, e - p);
    Soap s{Resolve(base, Tag(blk, "controlURL")), Tag(blk, "serviceType")};
    if (s.control.empty() || s.type.empty()) continue;
    if (s.type.find(":service:WANIPConnection:") != std::string::npos ||
        s.type.find(":service:WANPPPConnection:") != std::string::npos) {
      g.wans.push_back(s);
    } else if (s.type.find(":service:WANIPv6FirewallControl:") != std::string::npos && g.fw.control.empty()) {
      g.fw = s;
    }
  }
  if (g.wans.empty() && g.fw.control.empty()) return false;
  g.localIp = LocalIpToward(HostOf(location));
  g.ok = true;
  gw = g;
  return true;
}

std::string Arg(const char* n, const std::string& v) { return std::string("<") + n + ">" + v + "</" + n + ">"; }
std::string Arg(const char* n, int v) { return Arg(n, std::to_string(v)); }

int Call(const Soap& sv, const char* action, const std::string& args, std::string& resp) {
  std::string body = std::string("<?xml version=\"1.0\"?>\r\n") +
                     "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                     "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" +
                     action + " xmlns:u=\"" + sv.type + "\">" + args + "</u:" + action + "></s:Body></s:Envelope>\r\n";
  return Http(sv.control, L"POST", body, sv.type + "#" + action, resp);
}

int ErrorCode(const std::string& resp) {
  std::string e = Tag(resp, "errorCode");
  return e.empty() ? 0 : atoi(e.c_str());
}

bool ParseV4(const std::string& ip, uint8_t b[4]) {
  in_addr a{};
  if (inet_pton(AF_INET, ip.c_str(), &a) != 1) return false;
  memcpy(b, &a, 4);
  return true;
}

bool IsPublicV4(const std::string& ip) {
  uint8_t b[4];
  if (!ParseV4(ip, b)) return false;
  if (b[0] == 0 || b[0] == 10 || b[0] == 127) return false;
  if (b[0] == 172 && (b[1] & 0xF0) == 16) return false;
  if (b[0] == 192 && b[1] == 168) return false;
  if (b[0] == 169 && b[1] == 254) return false;
  if (b[0] == 100 && (b[1] & 0xC0) == 64) return false;  // 100.64.0.0/10: the internet company's own NAT (CGNAT)
  if (b[0] >= 224) return false;
  return true;
}

// ---------------------------------------------------------------- state
std::mutex g_mu;
std::condition_variable g_cv;
bool g_stop = false, g_wake = false;
uint64_t g_netAt = 0;  // when to act on a network change or a wake from sleep (NowMs; 0: none pending)
std::string g_netWhy;
std::thread g_thread;
int g_port = 0;
uint8_t g_flags = CHECKING;
std::string g_public;
std::string g_testLocation;
HANDLE g_addrNotify = nullptr;
HPOWERNOTIFY g_powerNotify = nullptr;

// worker-thread only
Gateway g_gw;
Soap g_wan;                 // the WAN service in use
int g_mappedExt = 0;        // the outside port the router forwards to this PC (0: none)
std::string g_mappedClient; // and the address it forwards it to
std::map<std::string, std::string> g_pinholes;  // IPv6 address -> the router's UniqueID
std::string g_problem;      // the last failure logged: one that repeats is logged once

void Problem(const std::string& what) {
  if (what == g_problem) return;
  g_problem = what;
  Log("remote: %s", what.c_str());
}

void Publish(uint8_t f, const std::string& pub) {
  std::lock_guard<std::mutex> lk(g_mu);
  if (f != g_flags || pub != g_public) Log("remote: flags 0x%02x %s", f, pub.c_str());
  g_flags = f;
  g_public = pub;
}

// ---------------------------------------------------------------- port forwarding (IPv4)
// The forwardings this PC asks for carry its name, so that it knows its own again after its address changed.
std::string MappingName() {
  std::string id = g_app ? Hex(g_app->cfg.hostId) : "";
  return id.size() >= 8 ? "DeskLink " + id.substr(0, 8) : "DeskLink";
}

struct Entry {
  std::string client, name;
  int port = 0;
};

// What the router forwards this outside TCP port to (GetSpecificPortMappingEntry). Returns the HTTP status (200: it
// forwards it; 0: no answer); `err` the UPnP error code (714: it forwards nothing there).
int GetEntry(const Soap& sv, int ext, Entry& e, int* err = nullptr) {
  std::string r;
  int code = Call(sv, "GetSpecificPortMappingEntry",
                  Arg("NewRemoteHost", "") + Arg("NewExternalPort", ext) + Arg("NewProtocol", "TCP"), r);
  if (code == 200) {
    e.client = Tag(r, "NewInternalClient");
    e.port = atoi(Tag(r, "NewInternalPort").c_str());
    e.name = Tag(r, "NewPortMappingDescription");
  }
  if (err) *err = code == 200 ? 0 : ErrorCode(r);
  return code;
}

int Delete(const Soap& sv, int ext) {
  std::string r;
  return Call(sv, "DeletePortMapping", Arg("NewRemoteHost", "") + Arg("NewExternalPort", ext) + Arg("NewProtocol", "TCP"), r);
}

// AddPortMapping for an hour or, where the router takes only permanent forwardings (725), for good.
int Add(const Soap& sv, int ext, int port, const std::string& client, int& err) {
  int code = 0;
  for (int lease : {kLeaseSeconds, 0}) {
    std::string resp;
    std::string args = Arg("NewRemoteHost", "") + Arg("NewExternalPort", ext) + Arg("NewProtocol", "TCP") +
                       Arg("NewInternalPort", port) + Arg("NewInternalClient", client) + Arg("NewEnabled", "1") +
                       Arg("NewPortMappingDescription", MappingName()) + Arg("NewLeaseDuration", lease);
    code = Call(sv, "AddPortMapping", args, resp);
    err = code == 200 ? 0 : ErrorCode(resp);
    if (err != 725) break;  // OnlyPermanentLeasesSupported: once more, permanent
  }
  return code;
}

enum class Map { OK, TAKEN, REFUSED, NO_ANSWER };

// Forwards an outside TCP port to this PC. The one it had last time comes first: two PCs behind one router then keep
// one each, and each phone keeps reaching its PC at the address it saved. Then 47810, 48817, 49817 ... 54817, the
// first that nobody else has.
Map MapPort(const Soap& sv, int port, const std::string& client, int& extOut) {
  std::vector<int> exts;
  int last = g_app ? g_app->cfg.RemotePort() : 0;
  if (last > 0 && last < 65536) exts.push_back(last);
  for (int i = 0; i < 8; i++) {
    int e = i == 0 ? port : port + 1000 * i + 7;
    if (e < 65536 && std::find(exts.begin(), exts.end(), e) == exts.end()) exts.push_back(e);
  }
  std::string name = MappingName();
  std::string taken;
  for (int ext : exts) {
    int err = 0;
    int code = Add(sv, ext, port, client, err);
    if (code == 200) {
      extOut = ext;
      return Map::OK;
    }
    if (code == 0 || code == 404) return Map::NO_ANSWER;  // its UPnP moved (it restarted) or stopped
    if (err != 718) {
      Problem(Sf("AddPortMapping %d refused (HTTP %d, error %d)", ext, code, err));
      return Map::REFUSED;  // not allowed, or the router won't do it
    }
    // ConflictInMappingEntry: the router forwards this port already. If to this PC (now, or at an address it had
    // before): take that down and ask again. Some routers answer 718 instead of renewing a forwarding, which would
    // then end when its hour is up.
    Entry e;
    bool known = GetEntry(sv, ext, e) == 200;
    bool mineNow = known && e.client == client && e.port == port;
    bool mineBefore = known && !mineNow && e.name == name;
    if (mineNow || mineBefore) {
      Delete(sv, ext);
      if (mineBefore) Log("remote: removed this PC's old forwarding of port %d (to %s)", ext, e.client.c_str());
      if (Add(sv, ext, port, client, err) == 200) {
        extOut = ext;
        return Map::OK;
      }
      Entry again;
      if (GetEntry(sv, ext, again) == 200 && again.client == client && again.port == port) {
        extOut = ext;
        return Map::OK;
      }
    }
    taken += (taken.empty() ? "" : ", ") + std::to_string(ext) +
             (known ? " (" + e.client + ":" + std::to_string(e.port) + " '" + e.name + "')" : "");
  }
  Problem("every outside port is taken: " + taken);
  return Map::TAKEN;
}

// Takes this PC's forwarding off the router, unless the router gave that port to someone else meanwhile.
void RemoveForwarding() {
  if (!g_mappedExt || g_wan.control.empty()) return;
  Entry e;
  if (GetEntry(g_wan, g_mappedExt, e) != 200 || (e.client == g_mappedClient && e.port == g_port)) Delete(g_wan, g_mappedExt);
  g_mappedExt = 0;
}

// Is the forwarding still on the router? One question that changes nothing. False: it's gone, or the router didn't
// answer (then it is looked for again).
bool StillForwarded() {
  if (!g_mappedExt || g_wan.control.empty()) return false;
  Entry e;
  int err = 0;
  int code = GetEntry(g_wan, g_mappedExt, e, &err);
  if (code == 200 && e.client == g_mappedClient && e.port == g_port) return true;
  if (code == 200) {
    Log("remote: the router now forwards port %d to %s ('%s'), not to this PC", g_mappedExt, e.client.c_str(),
        e.name.c_str());
    g_mappedExt = 0;  // someone else's: never take it down
  } else if (code == 0 || code == 404) {
    Log("remote: the router didn't answer at %s (%s): looking for it again", g_wan.control.c_str(),
        code ? "HTTP 404" : "no answer");
    g_gw.ok = false;  // its UPnP moved (it restarted)
  } else if (err == 714) {
    Log("remote: the router no longer forwards port %d: asking again", g_mappedExt);
  }
  // other answers: it can't say (no such question there), so ask for the forwarding again, which renews it
  return false;
}

// Where the router answered last time (kept in the config), if it's still this PC's router: asked when no router
// answers the search. Some routers don't answer a search sent straight to them, and their description often stays put.
std::string KnownLocation() {
  std::string loc = g_app ? g_app->cfg.RouterLocation() : "";
  if (loc.empty()) return "";
  std::string host = HostOf(loc);
  for (auto& n : RouterNets())
    for (auto& g : n.gateways)
      if (g == host) return loc;
  return "";
}

bool FindGateway() {
  std::vector<std::string> locs;
  int searched = 0;
  bool answered = true;  // some router answered the search (not only the address known from last time)
  if (!g_testLocation.empty()) {
    locs.push_back(g_testLocation);
  } else {
#ifdef DESKLINK_TESTING
    return false;  // test builds never look for the real router
#else
    locs = DiscoverLocations(searched);
    answered = !locs.empty();
    std::string known = KnownLocation();
    if (!known.empty() && std::find(locs.begin(), locs.end(), known) == locs.end()) locs.push_back(known);
#endif
  }
  if (locs.empty()) {
    Problem(Sf("no router answered (asked on %d network%s)", searched, searched == 1 ? "" : "s"));
    return false;
  }
  for (auto& l : locs) {
    Gateway g;
    if (!LoadGateway(l, g)) continue;
    if (g_app && g_testLocation.empty()) g_app->cfg.SetRouterLocation(l);
    g_gw = g;
    g_wan = {};
    for (auto& w : g.wans) {  // the WAN connection that has an internet address
      std::string r;
      if (Call(w, "GetExternalIPAddress", "", r) == 200 && !Tag(r, "NewExternalIPAddress").empty()) {
        g_wan = w;
        break;
      }
    }
    if (g_wan.control.empty() && !g.wans.empty()) g_wan = g.wans[0];
    Log("remote: router %s (%zu WAN services, IPv6 firewall control: %s), this PC is %s", l.c_str(), g.wans.size(),
        g.fw.control.empty() ? "no" : "yes", g.localIp.c_str());
    return true;
  }
  Problem(answered ? "couldn't read the router's description at " + locs[0] + (locs.size() > 1 ? " (nor at the others)" : "")
                   : Sf("no router answered (asked on %d network%s), nor at %s, where it was last time", searched,
                        searched == 1 ? "" : "s", locs[0].c_str()));
  return false;
}

// The router's IPv6 firewall: open DeskLink's port to this PC's stable addresses (IGD v2), or find it isn't blocking.
bool OpenV6(int port, const std::vector<std::string>& addrs) {
  if (g_gw.fw.control.empty() || addrs.empty()) return false;
  std::string r;
  if (Call(g_gw.fw, "GetFirewallStatus", "", r) != 200) return false;
  if (Tag(r, "FirewallEnabled") == "0") return true;  // nothing to open
  if (Tag(r, "InboundPinholeAllowed") != "1") return false;
  bool any = false;
  for (auto& a : addrs) {
    auto it = g_pinholes.find(a);
    if (it != g_pinholes.end()) {
      std::string r2;
      if (Call(g_gw.fw, "UpdatePinhole", Arg("UniqueID", it->second) + Arg("NewLeaseTime", kLeaseSeconds), r2) == 200) {
        any = true;
        continue;
      }
      g_pinholes.erase(it);
    }
    std::string r3;
    std::string args = Arg("RemoteHost", "") + Arg("RemotePort", 0) + Arg("InternalClient", a) + Arg("InternalPort", port) +
                       Arg("Protocol", 6) + Arg("LeaseTime", kLeaseSeconds);
    if (Call(g_gw.fw, "AddPinhole", args, r3) == 200) {
      g_pinholes[a] = Tag(r3, "UniqueID");
      any = true;
    } else {
      Log("remote: AddPinhole %s refused (error %d)", a.c_str(), ErrorCode(r3));
    }
  }
  return any;
}

enum class Outcome {
  FORWARDED,     // reachable at the router's internet address
  NOT_POSSIBLE,  // the internet company shares the address (CGNAT), or the router has no IPv4 forwarding at all
  FAILED,        // no router answered, or it wouldn't forward the port: try again soon
};

Outcome Refresh() {
  std::vector<std::string> v6 = StableGlobalIpv6();
  uint8_t f = 0;
  std::string pub;
  Outcome out = Outcome::FAILED;
  for (int round = 0; round < 2; round++) {  // twice when the router's UPnP moved (it restarted at another address)
    f = 0;
    pub.clear();
    out = Outcome::FAILED;
    if (!g_gw.ok && !FindGateway()) {
      f |= NO_UPNP;
      break;
    }
    std::string me = LocalIpToward(HostOf(g_gw.location));  // this PC's address may have changed since
    if (!me.empty()) g_gw.localIp = me;
    bool moved = false;
    if (g_wan.control.empty()) {
      out = Outcome::NOT_POSSIBLE;  // only IPv6 firewall control on this router
    } else {
      std::string r, ext;
      int code = Call(g_wan, "GetExternalIPAddress", "", r);
      if (code == 200) ext = Tag(r, "NewExternalIPAddress");
      if (code == 0 || code == 404) {
        moved = true;
      } else if (!ext.empty() && !IsPublicV4(ext)) {
        // The internet company shares one address between many homes (CGNAT): forwarding the port can't make the
        // PC reachable, and would only open it to that company's own network. So don't (and undo an older one).
        f |= SHARED_IPV4;
        RemoveForwarding();
        out = Outcome::NOT_POSSIBLE;
      } else {
        int extPort = 0;
        Map m = MapPort(g_wan, g_port, g_gw.localIp, extPort);
        if (m == Map::NO_ANSWER) {
          moved = true;
        } else if (m == Map::OK) {
          g_mappedExt = extPort;
          g_mappedClient = g_gw.localIp;
          if (g_app && g_app->cfg.RemotePort() != extPort) g_app->cfg.SetRemotePort(extPort);  // asked for first next time
          if (!ext.empty()) {
            f |= IPV4;
            pub = extPort == g_port ? ext : ext + ":" + std::to_string(extPort);
            out = Outcome::FORWARDED;
          } else {
            Problem(Sf("the router forwards port %d but doesn't say its internet address (HTTP %d)", extPort, code));
            f |= NO_UPNP;
          }
        } else {
          f |= NO_UPNP;  // it answers but won't forward the port
        }
      }
    }
    if (moved) {
      Problem("the router stopped answering at " + g_wan.control);
      g_gw.ok = false;  // look for it again: its UPnP may have restarted at another address
      f |= NO_UPNP;
      if (round == 0) continue;
      break;
    }
    if (OpenV6(g_port, v6)) f |= IPV6;
    break;
  }
  if (!v6.empty() && !(f & IPV6)) f |= IPV6_MAYBE;
  Publish(f, pub);
  if (out == Outcome::FORWARDED) g_problem.clear();  // a failure later on is logged again
  return out;
}

void RemoveAll() {
  RemoveForwarding();
  for (auto& p : g_pinholes) {
    std::string r;
    Call(g_gw.fw, "DeletePinhole", Arg("UniqueID", p.second), r);
  }
  g_pinholes.clear();
}

// ---------------------------------------------------------------- network changes and waking from sleep
void NetworkChanged(const char* why) {
  {
    std::lock_guard<std::mutex> lk(g_mu);
    if (!g_netAt) {  // the events of one change come together: act once, a few seconds after the first
      g_netAt = NowMs() + Ms(kSettle);
      g_netWhy = why;
    }
  }
  g_cv.notify_all();
}

VOID NETIOAPI_API_ OnAddressChange(PVOID, PMIB_UNICASTIPADDRESS_ROW, MIB_NOTIFICATION_TYPE type) {
  if (type != MibInitialNotification) NetworkChanged("the network changed");
}

ULONG CALLBACK OnPower(PVOID, ULONG type, PVOID) {
  if (type == PBT_APMRESUMEAUTOMATIC || type == PBT_APMRESUMESUSPEND) NetworkChanged("the PC woke up");
  return ERROR_SUCCESS;
}

// Waits `ms`, or less: until Stop, SetEnabled, or a network change or wake-up has settled.
void WaitFor(uint64_t ms) {
  std::unique_lock<std::mutex> lk(g_mu);
  uint64_t until = NowMs() + ms;
  for (;;) {
    if (g_stop || g_wake) return;
    uint64_t now = NowMs();
    uint64_t end = g_netAt ? std::min(until, g_netAt) : until;
    if (now >= end) return;
    g_cv.wait_for(lk, std::chrono::milliseconds(end - now));
  }
}

// The forwarding is asked for when DeskLink starts, looked at every 2 minutes and asked for again at once when the
// router lost it, renewed every 30 minutes, and asked for again a few seconds after the PC wakes up or its network
// changes. A failure is tried again in 15 s, 30 s, 1 min, then every 2 minutes (5 after half an hour).
void Loop() {
  WaitFor(Ms(3));  // let the network settle after boot
  bool active = false;
  uint64_t renewAt = 0;
  int failures = 0;
  Outcome last = Outcome::FAILED;
  for (;;) {
    std::string why;
    {
      std::lock_guard<std::mutex> lk(g_mu);
      if (g_stop) break;
      g_wake = false;
      if (g_netAt && NowMs() >= g_netAt) {
        why = g_netWhy;
        g_netAt = 0;
      }
    }
    if (!Enabled()) {
      if (active) RemoveAll();
      active = false;
      failures = 0;
      Publish(OFF, "");
      WaitFor(Ms(kRenewEvery));
      continue;
    }
    if (!why.empty()) {
      Log("remote: %s: looking for the router again", why.c_str());
      g_gw.ok = false;  // it may be another network now
      renewAt = 0;
    }
    if (!active || last != Outcome::FORWARDED || NowMs() >= renewAt || !StillForwarded()) {
      last = Refresh();
      active = true;
      renewAt = NowMs() + Ms(kRenewEvery);
    }
    failures = last == Outcome::FAILED ? failures + 1 : 0;
    WaitFor(last == Outcome::FORWARDED      ? Ms(kCheckEvery)
            : last == Outcome::NOT_POSSIBLE ? Ms(kRenewEvery)
                                            : Ms(RetryAfter(failures)));
  }
  if (active) RemoveAll();
}

}  // namespace

// ---------------------------------------------------------------- public
void Start(int port) {
  g_port = port;
#ifdef DESKLINK_TESTING
  if (g_opt.testRemoteFast) g_speed = 60;
#endif
  {
    std::lock_guard<std::mutex> lk(g_mu);
    g_flags = Enabled() ? CHECKING : OFF;
  }
#ifdef DESKLINK_TESTING
  if (g_testLocation.empty()) return;  // tests drive it with RefreshNowForTest
  if (g_opt.testNetworkChangeAt > 0) {
    std::thread([] {
      Sleep((DWORD)g_opt.testNetworkChangeAt * 1000);
      NetworkChanged("the network changed");
    }).detach();
  }
#endif
  NotifyUnicastIpAddressChange(AF_INET, OnAddressChange, nullptr, FALSE, &g_addrNotify);
  static DEVICE_NOTIFY_SUBSCRIBE_PARAMETERS power{OnPower, nullptr};
  PowerRegisterSuspendResumeNotification(DEVICE_NOTIFY_CALLBACK, &power, &g_powerNotify);
  g_thread = std::thread(Loop);
}

void Stop() {
  if (g_addrNotify) {
    CancelMibChangeNotify2(g_addrNotify);
    g_addrNotify = nullptr;
  }
  if (g_powerNotify) {
    PowerUnregisterSuspendResumeNotification(g_powerNotify);
    g_powerNotify = nullptr;
  }
  {
    std::lock_guard<std::mutex> lk(g_mu);
    g_stop = true;
  }
  g_cv.notify_all();
  if (g_thread.joinable()) g_thread.join();
}

bool Enabled() { return g_app ? g_app->cfg.RemoteAccess() : false; }

void SetEnabled(bool on) {
  if (!g_app) return;
  g_app->cfg.SetRemoteAccess(on);
  {
    std::lock_guard<std::mutex> lk(g_mu);
    g_flags = on ? CHECKING : OFF;
    if (!on) g_public.clear();
    g_wake = true;
  }
  g_cv.notify_all();
}

uint8_t Flags() {
  std::lock_guard<std::mutex> lk(g_mu);
  return g_flags;
}

std::string PublicAddress() {
  std::lock_guard<std::mutex> lk(g_mu);
  return g_public;
}

std::wstring Describe() {
  uint8_t f;
  std::string pub;
  {
    std::lock_guard<std::mutex> lk(g_mu);
    f = g_flags;
    pub = g_public;
  }
  if (f & OFF) return S(S_REMOTE_OFF);
  if (f & CHECKING) return S(S_REMOTE_CHECKING);
  if ((f & IPV4) && (f & IPV6)) return Fmt(S_REMOTE_READY, U2W(pub) + L" + IPv6");
  if (f & IPV4) return Fmt(S_REMOTE_READY, U2W(pub));
  if (f & IPV6) return Fmt(S_REMOTE_READY, L"IPv6");
  if (f & IPV6_MAYBE) return S(S_REMOTE_MAYBE_V6);
  if (f & SHARED_IPV4) return S(S_REMOTE_SHARED);
  return S(S_REMOTE_NO_UPNP);
}

bool IsLocalAddress(const std::string& ip) {
#ifdef DESKLINK_TESTING
  if (g_opt.testPeersAreInternet) return false;
#endif
  uint8_t b4[4];
  if (ParseV4(ip, b4)) return !IsPublicV4(ip) || b4[0] == 127;
  in6_addr a{};
  if (inet_pton(AF_INET6, ip.c_str(), &a) != 1) return false;
  const uint8_t* b = a.u.Byte;
  static const uint8_t kLoop[16] = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
  if (memcmp(b, kLoop, 16) == 0) return true;
  if (b[0] == 0xfe && (b[1] & 0xc0) == 0x80) return true;  // link-local
  if ((b[0] & 0xfe) == 0xfc) return true;                  // unique-local (home network, Tailscale)
  static const uint8_t kMapped[12] = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0xff, 0xff};
  if (memcmp(b, kMapped, 12) == 0) {
    char v4[INET_ADDRSTRLEN] = {};
    inet_ntop(AF_INET, b + 12, v4, sizeof(v4));
    return IsLocalAddress(v4);
  }
  return false;
}

// "::ffff:a.b.c.d" (IPv4 on a dual-stack socket) -> "a.b.c.d"; anything else as it is
static std::string PlainV4(const std::string& ip) {
  if (ip.size() > 7 && _strnicmp(ip.c_str(), "::ffff:", 7) == 0 && ip.find('.') != std::string::npos) return ip.substr(7);
  return ip;
}

static bool InCgnatRange(const std::string& ip) {  // 100.64.0.0/10: Tailscale, or an internet company's NAT
  uint8_t b[4];
  return ParseV4(PlainV4(ip), b) && b[0] == 100 && (b[1] & 0xC0) == 64;
}

std::vector<std::string> TailscaleAddresses() {
  std::vector<std::string> out;
  ULONG size = 16 * 1024;
  std::vector<uint8_t> buf(size);
  auto* aa = (IP_ADAPTER_ADDRESSES*)buf.data();
  ULONG flags = GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
  ULONG r = GetAdaptersAddresses(AF_INET, flags, nullptr, aa, &size);
  if (r == ERROR_BUFFER_OVERFLOW) {
    buf.resize(size);
    aa = (IP_ADAPTER_ADDRESSES*)buf.data();
    r = GetAdaptersAddresses(AF_INET, flags, nullptr, aa, &size);
  }
  if (r != NO_ERROR) return out;
  for (auto* a = aa; a; a = a->Next) {
    if (a->OperStatus != IfOperStatusUp) continue;
    std::wstring names = std::wstring(a->FriendlyName ? a->FriendlyName : L"") + L" " + (a->Description ? a->Description : L"");
    for (auto& c : names) c = (wchar_t)towlower(c);
    if (names.find(L"tailscale") == std::wstring::npos) continue;  // its adapter: "Tailscale" / "Tailscale Tunnel"
    for (auto* u = a->FirstUnicastAddress; u; u = u->Next) {
      if (u->Address.lpSockaddr->sa_family != AF_INET) continue;
      char host[INET_ADDRSTRLEN] = {};
      inet_ntop(AF_INET, &((sockaddr_in*)u->Address.lpSockaddr)->sin_addr, host, sizeof(host));
      out.push_back(host);
    }
  }
  return out;
}

bool IsHomeConnection(const std::string& peer, const std::string& ours, const std::vector<std::string>& tailscale) {
  if (!IsLocalAddress(peer)) return false;
  if (!InCgnatRange(peer)) return true;
  std::string me = PlainV4(ours);
  for (auto& t : tailscale)
    if (!me.empty() && t == me) return true;  // it came in through this PC's Tailscale
  return false;  // the same range on the internet company's side: a stranger
}

bool IsHomeConnection(const std::string& peer, const std::string& ours) {
  if (!InCgnatRange(peer)) return IsLocalAddress(peer);  // no need to look at the adapters
  return IsHomeConnection(peer, ours, TailscaleAddresses());
}

std::vector<std::string> GatewayAddresses() {
  std::vector<std::string> out;
  ULONG size = 16 * 1024;
  std::vector<uint8_t> buf(size);
  auto* aa = (IP_ADAPTER_ADDRESSES*)buf.data();
  ULONG flags = GAA_FLAG_INCLUDE_GATEWAYS | GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
  ULONG r = GetAdaptersAddresses(AF_UNSPEC, flags, nullptr, aa, &size);
  if (r == ERROR_BUFFER_OVERFLOW) {
    buf.resize(size);
    aa = (IP_ADAPTER_ADDRESSES*)buf.data();
    r = GetAdaptersAddresses(AF_UNSPEC, flags, nullptr, aa, &size);
  }
  if (r != NO_ERROR) return out;
  for (auto* a = aa; a; a = a->Next) {
    if (a->OperStatus != IfOperStatusUp) continue;
    for (auto* g = a->FirstGatewayAddress; g; g = g->Next) {
      char host[INET6_ADDRSTRLEN] = {};
      sockaddr* sa = g->Address.lpSockaddr;
      if (sa->sa_family == AF_INET) inet_ntop(AF_INET, &((sockaddr_in*)sa)->sin_addr, host, sizeof(host));
      else if (sa->sa_family == AF_INET6) inet_ntop(AF_INET6, &((sockaddr_in6*)sa)->sin6_addr, host, sizeof(host));
      if (host[0]) out.push_back(host);
    }
  }
  return out;
}

bool IsFromRouter(const std::string& peer, const std::vector<std::string>& gateways) {
  std::string p = PlainV4(peer);
  for (auto& g : gateways)
    if (!g.empty() && _stricmp(g.c_str(), p.c_str()) == 0) return true;
  return false;
}

bool IsFromRouter(const std::string& peer) {
  auto gateways = GatewayAddresses();
#ifdef DESKLINK_TESTING
  if (g_opt.testRouterIsLoopback) gateways.push_back("127.0.0.1");  // tests: this PC plays the router
#endif
  return IsFromRouter(peer, gateways);
}

std::vector<std::string> StableGlobalIpv6() {
  std::vector<std::string> stable, dhcp;
  ULONG size = 32 * 1024;
  std::vector<uint8_t> buf(size);
  auto* aa = (IP_ADAPTER_ADDRESSES*)buf.data();
  ULONG flags = GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
  ULONG r = GetAdaptersAddresses(AF_INET6, flags, nullptr, aa, &size);
  if (r == ERROR_BUFFER_OVERFLOW) {
    buf.resize(size);
    aa = (IP_ADAPTER_ADDRESSES*)buf.data();
    r = GetAdaptersAddresses(AF_INET6, flags, nullptr, aa, &size);
  }
  if (r != NO_ERROR) return {};
  for (auto* a = aa; a; a = a->Next) {
    if (a->OperStatus != IfOperStatusUp || a->IfType == IF_TYPE_SOFTWARE_LOOPBACK || a->IfType == IF_TYPE_TUNNEL) continue;
    for (auto* u = a->FirstUnicastAddress; u; u = u->Next) {
      if (u->Address.lpSockaddr->sa_family != AF_INET6 || u->DadState != IpDadStatePreferred) continue;
      const uint8_t* b = ((sockaddr_in6*)u->Address.lpSockaddr)->sin6_addr.u.Byte;
      if ((b[0] & 0xe0) != 0x20) continue;                                  // global unicast only
      if (b[0] == 0x20 && b[1] == 0x01 && b[2] == 0 && b[3] == 0) continue;  // Teredo
      if (b[0] == 0x20 && b[1] == 0x02) continue;                           // 6to4
      if (u->SuffixOrigin == IpSuffixOriginRandom) continue;                // temporary: changes every day
      char host[INET6_ADDRSTRLEN] = {};
      inet_ntop(AF_INET6, b, host, sizeof(host));
      (u->SuffixOrigin == IpSuffixOriginDhcp ? dhcp : stable).push_back(host);
    }
  }
  for (auto& d : dhcp) stable.push_back(d);
  if (stable.size() > 2) stable.resize(2);
  return stable;
}

#ifdef DESKLINK_TESTING
void SetTestLocation(const std::string& url) { g_testLocation = url; }

uint8_t RefreshNowForTest(int port) {
  g_port = port;
  Refresh();
  return Flags();
}

// Looks for the real router the way the agent does, and asks it only questions that change nothing: its address on
// the internet. Then once more with only the questions straight to the routers (no multicast).
int FindRouterSelfTest() {
  WSADATA wsa;
  WSAStartup(MAKEWORD(2, 2), &wsa);
  auto nets = RouterNets();
  Log("findtest: %zu network(s) with a router", nets.size());
  for (auto& n : nets) {
    std::string gws;
    for (auto& g : n.gateways) gws += (gws.empty() ? "" : ", ") + g;
    Log("findtest:   this PC %s, router %s", n.ip.c_str(), gws.c_str());
  }
  int failures = 0;
  for (bool multicast : {true, false}) {
    int searched = 0;
    uint64_t t0 = NowMs();
    auto locs = DiscoverLocations(searched, multicast);
    Log("findtest: %s on %d network(s): %zu answer(s) in %llu ms", multicast ? "multicast + direct" : "direct only",
        searched, locs.size(), (unsigned long long)(NowMs() - t0));
    for (auto& l : locs) Log("findtest:   %s", l.c_str());
    if (locs.empty()) {
      if (multicast) failures++;  // the direct question alone: some routers don't answer it (information only)
      continue;
    }
    Gateway g;
    if (!LoadGateway(locs[0], g)) {
      Log("findtest: FAIL couldn't read %s", locs[0].c_str());
      failures++;
      continue;
    }
    std::string ext;
    for (auto& w : g.wans) {
      std::string r;
      if (Call(w, "GetExternalIPAddress", "", r) == 200) ext = Tag(r, "NewExternalIPAddress");
      if (!ext.empty()) break;
    }
    Log("findtest: %zu WAN service(s), internet address %s, this PC %s", g.wans.size(), ext.empty() ? "?" : ext.c_str(),
        g.localIp.c_str());
    if (multicast) {  // what the agent asks when no router answers: the description where it was found
      std::string d;
      int code = Http(locs[0], L"GET", "", "", d);
      Log("findtest: asked straight at %s: HTTP %d", locs[0].c_str(), code);
      if (code != 200) failures++;
    }
  }
  Log("findtest: %s", failures ? "FAIL" : "PASS");
  return failures ? 1 : 0;
}
#endif

}  // namespace remote
