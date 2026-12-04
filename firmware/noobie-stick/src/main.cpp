// Noobie Stick — wrist display for the Noobie EUC app, on an M5Stack StickS3.
//
// Noobie (the phone app) is the only thing connected to the wheel. It sends this stick a
// small packet 4 times a second; the stick shows it and sends back button presses.
// The stick never talks to the wheel, so it can't change any wheel setting.
//
// Screens (side button = next screen):
//   1. Ride  — big speed, battery, Safe speed, green/yellow/red load bar
//   2. Load  — the whole screen is the load colour, with the load % in big numbers
//   3. Info  — trip distance, temperature, alarm, recording / GPS
// Front button: Noobie says your status out loud. Hold the front button 1.5 s: mark a hazard
// (pothole, glass...) on your map. Hold the side button: beeps on/off.
// EMERGENCY: hold BOTH buttons for 3 seconds. Noobie counts down 10 s (any button cancels),
// then texts your emergency contact your location and calls them.
// GUARD: when the phone's anti-theft guard goes off, the stick flashes red and beeps;
// any button stops it.
//
// Packet layout must match app/src/main/java/org/noobie/app/ble/StickPacket.kt.
// Licence: AGPL-3.0.

#include <M5Unified.h>
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>

// ---------------------------------------------------------------- Bluetooth IDs
static const char *SERVICE_UUID = "4e6f6f62-6965-5374-6963-6b0000000001";
static const char *DATA_UUID    = "4e6f6f62-6965-5374-6963-6b0000000002";
static const char *BUTTON_UUID  = "4e6f6f62-6965-5374-6963-6b0000000003";
static const char *DEVICE_NAME  = "Noobie Stick";

// ---------------------------------------------------------------- Packet
static const uint8_t PACKET_VERSION = 1;
static const int PACKET_SIZE = 16;
static const uint8_t UNKNOWN = 255;
static const uint8_t FLAG_METRIC = 1, FLAG_WHEEL = 2, FLAG_RECORDING = 4, FLAG_GPS_LOST = 8;
static const int YELLOW_WIDTH = 20;   // yellow starts this many load points below the alarm

enum ButtonCode : uint8_t { A_SHORT = 1, A_LONG = 2, B_SHORT = 3, B_LONG = 4, SOS = 5, SOS_CANCEL = 6 };
static const uint32_t SOS_HOLD_MS = 3000;

struct Info {
  bool metric = false, wheelLive = false, recording = false, gpsLost = false;
  float speed = 0;          // rider's units
  int battery = -1;         // %, -1 unknown
  int load = -1;            // %, -1 unknown
  int alarm = 80;           // power alarm %
  float safeSpeed = -1;     // -1 unknown
  int temperature = INT16_MIN;
  float trip = 0;
  int speedAlert = 0;
  int sos = 0;              // 0 none, 1-10 countdown, 200 sent, 201 cancelled, 202 failed
  int guard = 0;            // 0 off, 1 on, 2 alarm
};

static portMUX_TYPE packetLock = portMUX_INITIALIZER_UNLOCKED;
static uint8_t lastPacket[PACKET_SIZE];
static volatile uint32_t lastPacketMs = 0;
static volatile bool havePacket = false;
static volatile bool phoneConnected = false;

static uint16_t u16(const uint8_t *b, int at) { return (uint16_t)b[at] | ((uint16_t)b[at + 1] << 8); }

static bool decode(const uint8_t *b, Info &i) {
  if (b[0] != PACKET_VERSION) return false;
  uint8_t f = b[1];
  i.metric = f & FLAG_METRIC;
  i.wheelLive = f & FLAG_WHEEL;
  i.recording = f & FLAG_RECORDING;
  i.gpsLost = f & FLAG_GPS_LOST;
  i.speed = u16(b, 2) / 10.0f;
  i.battery = b[4] == UNKNOWN ? -1 : b[4];
  i.load = b[5] == UNKNOWN ? -1 : b[5];
  i.alarm = b[6];
  uint16_t safe = u16(b, 7);
  i.safeSpeed = safe == 0 ? -1 : safe / 10.0f;
  i.temperature = (int16_t)u16(b, 9);
  i.trip = u16(b, 11) / 10.0f;
  i.speedAlert = b[13];
  i.sos = b[14];
  i.guard = b[15];
  return true;
}

// ---------------------------------------------------------------- BLE server
static BLECharacteristic *buttonChar = nullptr;

class ServerCallbacks : public BLEServerCallbacks {
  void onConnect(BLEServer *) override { phoneConnected = true; }
  void onDisconnect(BLEServer *) override {
    phoneConnected = false;
    havePacket = false;
    BLEDevice::startAdvertising();   // let Noobie find us again
  }
};

class DataCallbacks : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic *c) override {
    std::string v = c->getValue();
    if (v.size() < PACKET_SIZE) return;
    portENTER_CRITICAL(&packetLock);
    memcpy(lastPacket, v.data(), PACKET_SIZE);
    lastPacketMs = millis();
    havePacket = true;
    portEXIT_CRITICAL(&packetLock);
  }
};

static void startBle() {
  BLEDevice::init(DEVICE_NAME);
  BLEServer *server = BLEDevice::createServer();
  server->setCallbacks(new ServerCallbacks());
  BLEService *service = server->createService(SERVICE_UUID);

  BLECharacteristic *data = service->createCharacteristic(
      DATA_UUID, BLECharacteristic::PROPERTY_WRITE | BLECharacteristic::PROPERTY_WRITE_NR);
  data->setCallbacks(new DataCallbacks());

  buttonChar = service->createCharacteristic(BUTTON_UUID, BLECharacteristic::PROPERTY_NOTIFY);
  buttonChar->addDescriptor(new BLE2902());
  service->start();

  // The service ID goes in the advert (Noobie searches by it); the name in the scan reply.
  BLEAdvertising *adv = BLEDevice::getAdvertising();
  BLEAdvertisementData advData;
  advData.setFlags(0x06);
  advData.setCompleteServices(BLEUUID(SERVICE_UUID));
  BLEAdvertisementData scanReply;
  scanReply.setName(DEVICE_NAME);
  adv->setAdvertisementData(advData);
  adv->setScanResponseData(scanReply);
  BLEDevice::startAdvertising();
}

static void sendButton(ButtonCode code) {
  if (!phoneConnected || buttonChar == nullptr) return;
  uint8_t v = code;
  buttonChar->setValue(&v, 1);
  buttonChar->notify();
}

// ---------------------------------------------------------------- Colours and sound
static const uint32_t C_GROUND = 0x0B0E13, C_CARD = 0x161B24, C_TEXT = 0xE8EDF5, C_MUTED = 0x8A94A6;
static const uint32_t C_ACCENT = 0x3FD0C0, C_GREEN = 0x2ECC71, C_YELLOW = 0xF5C542, C_RED = 0xF0483E;

// Named LoadBand::Green etc. because M5GFX already uses the plain names GREEN, YELLOW and RED.
enum class LoadBand { Green, Yellow, Red, None };

static LoadBand band(int load, int alarm) {
  if (load < 0) return LoadBand::None;
  if (load >= alarm) return LoadBand::Red;
  if (load >= alarm - YELLOW_WIDTH) return LoadBand::Yellow;
  return LoadBand::Green;
}

static uint32_t bandColour(LoadBand b) {
  switch (b) {
    case LoadBand::Green: return C_GREEN;
    case LoadBand::Yellow: return C_YELLOW;
    case LoadBand::Red: return C_RED;
    default: return C_MUTED;
  }
}

static bool beepsOn = true;
static uint32_t lastRedBeepMs = 0;
static bool overSpeed = false;

static void beepRed() {
  M5.Speaker.tone(2800, 90);
  delay(130);
  M5.Speaker.tone(2800, 90);
}

static void beepSpeed() { M5.Speaker.tone(1800, 160); }

// ---------------------------------------------------------------- Drawing
static M5Canvas canvas(&M5.Display);
static int screenNo = 0;             // 0 ride, 1 load, 2 info
static const int SCREENS = 3;
static const char *speedUnit(const Info &i) { return i.metric ? "km/h" : "mph"; }
static const char *distUnit(const Info &i) { return i.metric ? "km" : "mi"; }

static void drawStickBattery(int x, int y) {
  int level = M5.Power.getBatteryLevel();
  if (level < 0 || level > 100) return;
  canvas.drawRect(x, y, 22, 10, C_MUTED);
  canvas.fillRect(x + 22, y + 3, 2, 4, C_MUTED);
  int w = 20 * level / 100;
  canvas.fillRect(x + 1, y + 1, w, 8, level <= 20 ? C_RED : C_MUTED);
}

static void drawWaiting(const char *title, const char *line) {
  canvas.fillScreen(C_GROUND);
  canvas.setTextColor(C_ACCENT);
  canvas.setFont(&fonts::FreeSansBold12pt7b);
  canvas.setTextDatum(middle_center);
  canvas.drawString("Noobie", 120, 40);
  canvas.setFont(&fonts::FreeSans9pt7b);
  canvas.setTextColor(C_TEXT);
  canvas.drawString(title, 120, 76);
  canvas.setTextColor(C_MUTED);
  canvas.drawString(line, 120, 102);
  drawStickBattery(212, 4);
}

static void drawRide(const Info &i) {
  LoadBand b = band(i.load, i.alarm);
  canvas.fillScreen(C_GROUND);

  // Top line: wheel battery, Safe speed, stick battery
  canvas.setFont(&fonts::FreeSansBold9pt7b);
  canvas.setTextDatum(top_left);
  if (i.battery >= 0) {
    canvas.setTextColor(i.battery <= 20 ? C_RED : (i.battery <= 40 ? C_YELLOW : C_TEXT));
    canvas.drawString(String(i.battery) + "%", 6, 4);
  } else {
    canvas.setTextColor(C_MUTED);
    canvas.drawString("--%", 6, 4);
  }
  if (i.guard == 1) {
    canvas.setTextDatum(top_center);
    canvas.setTextColor(C_YELLOW);
    canvas.drawString("GUARD ON", 120, 4);
  } else if (i.safeSpeed > 0) {
    canvas.setTextDatum(top_center);
    canvas.setTextColor(C_ACCENT);
    canvas.drawString("SAFE " + String((int)lroundf(i.safeSpeed)), 120, 4);
  }
  drawStickBattery(212, 6);

  // Big speed (red at or over your speed alert)
  bool fast = i.speedAlert > 0 && i.speed >= i.speedAlert;
  canvas.setTextColor(fast ? C_RED : C_TEXT);
  canvas.setFont(&fonts::Font7);          // 7-segment digits, 48 px
  canvas.setTextSize(1.25f);
  canvas.setTextDatum(middle_center);
  canvas.drawString(String((int)lroundf(i.speed)), 104, 64);
  canvas.setTextSize(1);
  canvas.setFont(&fonts::FreeSans9pt7b);
  canvas.setTextColor(C_MUTED);
  canvas.setTextDatum(middle_left);
  canvas.drawString(speedUnit(i), 178, 74);

  // Load bar along the bottom
  int barY = 106, barH = 26;
  canvas.fillRoundRect(2, barY, 236, barH, 6, C_CARD);
  if (i.load >= 0) {
    int w = min(236, 236 * i.load / 100);
    canvas.fillRoundRect(2, barY, max(w, 12), barH, 6, bandColour(b));
    // alarm marker
    int ax = 2 + 236 * i.alarm / 100;
    canvas.drawFastVLine(ax, barY - 3, barH + 6, C_TEXT);
  }
  canvas.setFont(&fonts::FreeSansBold9pt7b);
  canvas.setTextDatum(middle_left);
  canvas.setTextColor(b == LoadBand::Yellow || b == LoadBand::Green ? C_GROUND : C_TEXT);
  canvas.drawString(i.load >= 0 ? "LOAD " + String(i.load) + "%" : "LOAD --", 10, barY + barH / 2 + 1);
}

static void drawLoad(const Info &i) {
  LoadBand b = band(i.load, i.alarm);
  uint32_t bg = bandColour(b);
  uint32_t fg = (b == LoadBand::Red || b == LoadBand::None) ? C_TEXT : C_GROUND;
  canvas.fillScreen(bg);
  canvas.setTextColor(fg);
  canvas.setTextDatum(middle_center);
  canvas.setFont(&fonts::Font7);
  canvas.setTextSize(1.4f);
  canvas.drawString(i.load >= 0 ? String(i.load) : String("--"), 110, 60);
  canvas.setTextSize(1);
  canvas.setFont(&fonts::FreeSansBold12pt7b);
  canvas.drawString("%", 200, 72);
  canvas.setFont(&fonts::FreeSans9pt7b);
  canvas.drawString("LOAD  ·  alarm " + String(i.alarm) + "%", 120, 120);
}

static void infoRow(int y, const String &label, const String &value, uint32_t colour = C_TEXT) {
  canvas.setTextDatum(middle_left);
  canvas.setTextColor(C_MUTED);
  canvas.drawString(label, 8, y);
  canvas.setTextDatum(middle_right);
  canvas.setTextColor(colour);
  canvas.drawString(value, 232, y);
}

static void drawInfo(const Info &i) {
  canvas.fillScreen(C_GROUND);
  canvas.setFont(&fonts::FreeSans9pt7b);
  infoRow(14, "Trip", String(i.trip, 1) + " " + distUnit(i));
  infoRow(38, "Temperature", i.temperature == INT16_MIN ? String("--")
                                 : String(i.temperature) + (i.metric ? " C" : " F"));
  infoRow(62, "Safe speed", i.safeSpeed > 0 ? String((int)lroundf(i.safeSpeed)) + " " + speedUnit(i) : String("--"));
  infoRow(86, "Power alarm", String(i.alarm) + "%");
  String rec = i.recording ? (i.gpsLost ? "Recording · GPS lost" : "Recording") : "Not recording";
  infoRow(110, "Recording", rec, i.gpsLost ? C_YELLOW : (i.recording ? C_ACCENT : C_MUTED));
  infoRow(128, "Beeps", beepsOn ? "on" : "off", C_MUTED);
}

// ---------------------------------------------------------------- Emergency screens
static void drawCentre(uint32_t bg, uint32_t fg, const String &big, const String &line1, const String &line2) {
  canvas.fillScreen(bg);
  canvas.setTextColor(fg);
  canvas.setTextDatum(middle_center);
  canvas.setFont(&fonts::FreeSansBold18pt7b);
  canvas.drawString(big, 120, 40);
  canvas.setFont(&fonts::FreeSansBold9pt7b);
  canvas.drawString(line1, 120, 88);
  canvas.setFont(&fonts::FreeSans9pt7b);
  canvas.drawString(line2, 120, 114);
}

static void drawSos(int code) {
  if (code >= 1 && code <= 10)
    drawCentre(C_RED, C_TEXT, "SOS  " + String(code), "Texting & calling your contact", "Press any button to CANCEL");
  else if (code == 200)
    drawCentre(C_RED, C_TEXT, "SOS SENT", "Text sent, calling your contact", "Stay where you are if you can");
  else if (code == 201)
    drawCentre(C_CARD, C_TEXT, "Cancelled", "No text or call was sent", "");
  else
    drawCentre(C_YELLOW, C_GROUND, "SOS FAILED", "Check Noobie on your phone", "Call for help yourself");
}

static void drawHoldProgress(uint32_t heldMs) {
  canvas.fillScreen(C_GROUND);
  canvas.setTextColor(C_TEXT);
  canvas.setTextDatum(middle_center);
  canvas.setFont(&fonts::FreeSansBold12pt7b);
  canvas.drawString("Keep holding for SOS", 120, 44);
  int w = min<int>(220, 220 * heldMs / SOS_HOLD_MS);
  canvas.drawRoundRect(10, 76, 220, 22, 6, C_MUTED);
  canvas.fillRoundRect(10, 76, max(w, 8), 22, 6, C_RED);
  canvas.setFont(&fonts::FreeSans9pt7b);
  canvas.setTextColor(C_MUTED);
  canvas.drawString("Let go to stop", 120, 118);
}

// ---------------------------------------------------------------- Setup / loop
static uint32_t lastPhoneSeenMs = 0;
static bool bothDown = false, sosRequested = false, suppressButtons = false;
static uint32_t bothSinceMs = 0, sosPendingUntilMs = 0, noPhoneUntilMs = 0;
static int lastSosSecond = 0;
static uint32_t lastGuardBeepMs = 0;
static uint32_t hazardShownUntilMs = 0;
static const uint32_t STALE_MS = 2000;             // no packet for 2 s = no live data
static const uint32_t POWER_OFF_MS = 10UL * 60 * 1000;  // no phone for 10 min = switch off

void setup() {
  auto cfg = M5.config();
  M5.begin(cfg);
  M5.Display.setRotation(1);       // landscape, buttons on the right
  M5.Display.setBrightness(110);
  M5.Speaker.setVolume(150);       // under 75 %: M5Stack warns louder can reboot on battery
  M5.BtnA.setHoldThresh(1500);     // single-button holds need 1.5 s, so pressing both for SOS
  M5.BtnB.setHoldThresh(1500);     // never also fires "say status" or "beeps off"
  canvas.setColorDepth(16);
  canvas.createSprite(M5.Display.width(), M5.Display.height());
  startBle();
  lastPhoneSeenMs = millis();
  M5.Speaker.tone(2200, 60);
}

void loop() {
  M5.update();
  uint32_t now = millis();

  // Latest packet
  Info i;
  bool fresh = false;
  uint8_t copy[PACKET_SIZE];
  portENTER_CRITICAL(&packetLock);
  bool have = havePacket;
  uint32_t at = lastPacketMs;
  if (have) memcpy(copy, lastPacket, PACKET_SIZE);
  portEXIT_CRITICAL(&packetLock);
  if (have && now - at < STALE_MS && decode(copy, i)) fresh = true;

  // ---- Buttons ----
  // Both held for 3 s = emergency. While both are (or were) down, single-button actions are ignored
  // until both are let go.
  bool aDown = M5.BtnA.isPressed(), bDown = M5.BtnB.isPressed();
  bool sosActive = fresh && i.sos >= 1 && i.sos <= 10;
  if (aDown && bDown) {
    if (!bothDown) { bothDown = true; bothSinceMs = now; }
    suppressButtons = true;
    if (!sosRequested && now - bothSinceMs >= SOS_HOLD_MS) {
      sosRequested = true;
      if (phoneConnected) {
        sendButton(SOS);
        sosPendingUntilMs = now + 3000;   // show the SOS screen until the phone's countdown arrives
        M5.Speaker.tone(2000, 300);
      } else {
        noPhoneUntilMs = now + 6000;
        M5.Speaker.tone(600, 800);
      }
    }
  } else {
    bothDown = false;
    sosRequested = false;
  }
  bool ignore = suppressButtons;
  if (!aDown && !bDown) suppressButtons = false;

  if (sosActive || now < sosPendingUntilMs) {
    // Countdown running: ANY button cancels.
    if (!ignore && (M5.BtnA.wasPressed() || M5.BtnB.wasPressed())) {
      sendButton(SOS_CANCEL);
      sosPendingUntilMs = 0;
      M5.Speaker.tone(1200, 120);
    }
  } else if (!ignore) {
    if (M5.BtnA.wasClicked()) sendButton(A_SHORT);
    if (M5.BtnA.wasHold()) {        // hold front button: mark a hazard on the map
      sendButton(A_LONG);
      hazardShownUntilMs = now + 1500;
      M5.Speaker.tone(1500, 80);
      delay(100);
      M5.Speaker.tone(2500, 120);
    }
    if (M5.BtnB.wasClicked()) {
      screenNo = (screenNo + 1) % SCREENS;
      sendButton(B_SHORT);
    }
    if (M5.BtnB.wasHold()) {
      beepsOn = !beepsOn;
      if (beepsOn) M5.Speaker.tone(2200, 80);
      sendButton(B_LONG);
    }
  }

  if (phoneConnected) lastPhoneSeenMs = now;
  else if (now - lastPhoneSeenMs > POWER_OFF_MS) M5.Power.powerOff();

  if (!(fresh && i.sos != 0)) lastSosSecond = 0;

  // Draw (emergency screens first)
  if (bothDown && !sosRequested && now - bothSinceMs > 300) {
    drawHoldProgress(now - bothSinceMs);
  } else if (now < noPhoneUntilMs) {
    drawCentre(C_YELLOW, C_GROUND, "NO PHONE", "SOS can't be sent", "Call for help yourself");
  } else if (fresh && i.guard == 2) {
    bool flash = (now / 400) % 2 == 0;
    drawCentre(flash ? C_RED : C_GROUND, C_TEXT, "ALARM", "Check your wheel!", "Any button stops it");
    if (now - lastGuardBeepMs > 900) {
      M5.Speaker.tone(3200, 400);
      lastGuardBeepMs = now;
    }
  } else if (fresh && i.sos != 0) {
    sosPendingUntilMs = 0;
    if (i.sos >= 1 && i.sos <= 10 && i.sos != lastSosSecond) M5.Speaker.tone(2400, 120);
    lastSosSecond = i.sos;
    drawSos(i.sos);
  } else if (now < hazardShownUntilMs) {
    drawCentre(C_YELLOW, C_GROUND, "HAZARD", "Marking it on your map", "");
  } else if (now < sosPendingUntilMs) {
    drawCentre(C_RED, C_TEXT, "SOS", "Asking Noobie...", "Press any button to CANCEL");
  } else if (!phoneConnected) {
    drawWaiting("Waiting for Noobie", "Open Noobie on your phone");
  } else if (!fresh || !i.wheelLive) {
    drawWaiting("Phone connected", "No wheel data yet");
  } else {
    switch (screenNo) {
      case 0: drawRide(i); break;
      case 1: drawLoad(i); break;
      default: drawInfo(i); break;
    }
    // Sounds: load red → two beeps, repeated every 3 s while red; speed alert → one beep.
    if (beepsOn) {
      if (band(i.load, i.alarm) == LoadBand::Red) {
        if (now - lastRedBeepMs > 3000) {
          beepRed();
          lastRedBeepMs = now;
        }
      }
      bool fast = i.speedAlert > 0 && i.speed >= i.speedAlert;
      if (fast && !overSpeed) beepSpeed();
      overSpeed = fast ? true : (i.speed < i.speedAlert - 1 ? false : overSpeed);
    }
  }
  canvas.pushSprite(0, 0);
  delay(50);
}
