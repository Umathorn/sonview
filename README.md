# SonView

ควบคุมมือถือ Android จากคอมพิวเตอร์ Windows ผ่านอินเทอร์เน็ต
Remote-control an Android phone from a Windows PC over the internet.

**วิธีใช้:** เปิดแอป SonView บนมือถือ → กด **เปิดใช้งาน** → จะได้รหัส 6 หลัก → บนคอม เปิดเว็บ SonView แล้วใส่รหัส

## โครงสร้าง

| โฟลเดอร์ | คืออะไร |
|---|---|
| `server/` | เซิร์ฟเวอร์ Node.js: จับคู่มือถือกับคอมด้วยรหัส 6 หลัก, ส่งต่อสัญญาณ WebRTC และเสิร์ฟหน้าเว็บ |
| `web/` | เว็บไคลเอนต์ฝั่งคอม: ดูจอ, คลิก = แตะ, ลาก = ปัด, คลิกขวา/Esc = ย้อนกลับ, ล้อเมาส์ = เลื่อน, พิมพ์/วาง (Ctrl+V) ลงช่องที่โฟกัสบนมือถือ |
| `web/dev/phone.html` | มือถือจำลองในเบราว์เซอร์ ไว้ทดสอบเว็บโดยไม่ต้องใช้มือถือจริง |
| `android/` | แอป Android (Kotlin): MediaProjection จับภาพจอ → WebRTC, AccessibilityService รับการแตะ/ปัด/พิมพ์ |

ภาพและการควบคุมวิ่งตรงระหว่างมือถือกับคอมแบบ peer-to-peer (เข้ารหัส DTLS/SRTP) เซิร์ฟเวอร์ใช้แค่ตอนจับคู่ ถ้าเชื่อมตรงไม่ได้ (เช่นเน็ตมือถือบางเครือข่าย) ต้องมี TURN server ช่วยส่งต่อ

## รันเซิร์ฟเวอร์

```bash
cd server
npm install
npm start            # http://localhost:8080
npm test             # unit tests
```

ทดสอบโดยไม่มีมือถือ: เปิด `http://localhost:8080/dev/phone.html` ในแท็บหนึ่ง แล้วเอารหัสไปใส่ที่ `http://localhost:8080` ในอีกแท็บ

ตัวแปรสภาพแวดล้อม:
- `PORT` — พอร์ต (ค่าเริ่มต้น 8080)
- `ICE_SERVERS` — JSON ของ STUN/TURN เช่น
  `[{"urls":"stun:stun.l.google.com:19302"},{"urls":"turn:turn.example.com:3478","username":"u","credential":"p"}]`

ใช้งานข้ามอินเทอร์เน็ตจริง: deploy ด้วย `server/Dockerfile` (build จากรากของ repo: `docker build -f server/Dockerfile .`) ไปที่ VPS หรือบริการคลาวด์ที่มี **HTTPS** (เบราว์เซอร์ต้องใช้ https/wss) แล้วติดตั้ง TURN (เช่น coturn) หรือใช้บริการ TURN

## สร้างแอป Android

เปิดโฟลเดอร์ `android/` ใน Android Studio แล้วกด Run หรือใช้คำสั่ง:

```bash
cd android
./gradlew assembleDebug -Psonview.server=wss://your-server.example.com/ws
# ไฟล์ APK: app/build/outputs/apk/debug/app-debug.apk
```

Build สำหรับ Google Play (ไฟล์ AAB ลงชื่อ): ดู [docs/play/PLAY-RELEASE-th.md](docs/play/PLAY-RELEASE-th.md)

ค่าเริ่มต้นของ `sonview.server` คือ `ws://10.0.2.2:8080/ws` (เซิร์ฟเวอร์บนคอมเครื่องเดียวกัน เมื่อรันในอีมูเลเตอร์)

ครั้งแรกบนมือถือ:
1. กด **เปิดใช้งาน** แล้วกด "เริ่มเลย" ที่หน้าต่างขออนุญาตแชร์จอ (Android ถามทุกครั้งที่เริ่มแชร์ ระบบบังคับ)
2. ให้คอมควบคุมได้: กดปุ่ม **เปิดการควบคุม** → เลือก SonView ในหน้า Accessibility แล้วเปิดสวิตช์ (ทำครั้งเดียว)
   (แอปจะแสดงหน้าแจ้งข้อมูลให้กด "ยอมรับ" ก่อน ตามนโยบาย Google Play)
   ถ้าติดตั้งจากไฟล์ APK บน Android 13+ แล้วสวิตช์กดไม่ได้: ตั้งค่า → แอป → SonView → ⋮ → "อนุญาตการตั้งค่าที่จำกัด"

## สถานะ / แผน

- [x] เฟส 1: ดูจอมือถือจากเว็บข้ามอินเทอร์เน็ต
- [x] เฟส 2 (เบื้องต้น): แตะ, กดค้าง, ปัด, เลื่อน, Back/Home/Recents, พิมพ์, วางข้อความ
- [x] เฟส 3 (บางส่วน): กด "อนุญาต" บนมือถือก่อนให้คอมเข้า, "อนุญาตเสมอ" จำคอมไว้, หน้าแจ้งการใช้ Accessibility
- [ ] เฟส 3 ที่เหลือ: หน้าแนะนำการตั้งค่าครั้งแรก
- [ ] ขึ้น Google Play: ดู [docs/play/PLAY-RELEASE-th.md](docs/play/PLAY-RELEASE-th.md)
- [ ] เฟส 4: เสียง, คลิปบอร์ดสองทาง, ส่งไฟล์, โปรแกรม Windows (.exe)

ความปลอดภัย: คอมที่มีรหัสต้องได้รับการกด "อนุญาต" บนมือถือก่อนจึงจะเห็นจอ (ไม่ตอบภายใน 60 วินาที = ปฏิเสธ) และจำกัดการเดารหัสผิด 10 ครั้ง/นาที/IP
