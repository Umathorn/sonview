# SonView

ควบคุมมือถือ Android จากคอมพิวเตอร์ Windows ผ่านอินเทอร์เน็ต
Remote-control an Android phone from a Windows PC over the internet.

**วิธีใช้:** เปิดแอป SonView บนมือถือ → กด **เปิดใช้งาน** → จะได้รหัส 6 หลัก → บนคอม เปิดเว็บ SonView แล้วใส่รหัส → กด **อนุญาต** บนมือถือ (ติ๊ก "จำคอมเครื่องนี้" ถ้าเป็นคอมของตัวเอง ครั้งหน้าจะไม่ถามอีก)

## โครงสร้าง

| โฟลเดอร์ | คืออะไร |
|---|---|
| `server/` | เซิร์ฟเวอร์ Node.js: จับคู่มือถือกับคอมด้วยรหัส 6 หลัก, ส่งต่อสัญญาณ WebRTC และเสิร์ฟหน้าเว็บ |
| `web/` | เว็บไคลเอนต์ฝั่งคอม: ดูจอ, คลิก = แตะ, ลาก = ปัด, คลิกขวา/Esc = ย้อนกลับ, ล้อเมาส์ = เลื่อน, พิมพ์/วาง (Ctrl+V) ลงช่องที่โฟกัสบนมือถือ |
| `web/dev/phone.html` | มือถือจำลองในเบราว์เซอร์ ไว้ทดสอบเว็บโดยไม่ต้องใช้มือถือจริง |
| `deploy/` | Docker Compose สำหรับรันบนเครื่อง server ผ่าน Cloudflare Tunnel |
| `android/` | แอป Android (Kotlin): MediaProjection จับภาพจอ → WebRTC, AccessibilityService รับการแตะ/ปัด/พิมพ์ |

ภาพและการควบคุมวิ่งตรงระหว่างมือถือกับคอมแบบ peer-to-peer (เข้ารหัส DTLS/SRTP) เซิร์ฟเวอร์ใช้แค่ตอนจับคู่ ถ้าเชื่อมตรงไม่ได้ (เช่นเน็ตมือถือบางเครือข่าย) ต้องมี TURN server ช่วยส่งต่อ

## รันเซิร์ฟเวอร์

```bash
cd server
npm install
npm start            # http://localhost:8080
npm test             # unit tests
```

ทดสอบโดยไม่มีมือถือ: เปิด `http://localhost:8080/dev/phone.html` ในหน้าต่างหนึ่ง แล้วเอารหัสไปใส่ที่ `http://localhost:8080` ในอีกหน้าต่าง แล้วกดอนุญาตที่มือถือจำลอง (ใช้คนละหน้าต่าง ไม่ใช่คนละแท็บ: แท็บที่อยู่เบื้องหลังจะหยุดวาดภาพ)

ตัวแปรสภาพแวดล้อม:
- `PORT` — พอร์ต (ค่าเริ่มต้น 8080)
- `APPROVAL_TIMEOUT_MS` — เวลารอให้กดอนุญาตบนมือถือ (ค่าเริ่มต้น 60000 = 1 นาที)
- `TRUST_PROXY_HEADER` — ถ้าอยู่หลัง proxy/tunnel ให้ใส่ชื่อ header ที่มี IP จริงของผู้ใช้ (Cloudflare Tunnel: `cf-connecting-ip`) ใช้กับการจำกัดการเดารหัส ถ้าผู้ใช้ต่อตรงไม่ผ่าน proxy อย่าตั้ง เพราะ header ปลอมได้
- `ICE_SERVERS` — JSON ของ STUN/TURN เช่น
  `[{"urls":"stun:stun.l.google.com:19302"},{"urls":"turn:turn.example.com:3478","username":"u","credential":"p"}]`

## ใช้งานข้ามอินเทอร์เน็ต: เครื่อง server + Cloudflare Tunnel

เครื่อง server ไม่ต้องเปิดพอร์ตหรือมี IP สาธารณะ tunnel จะต่อออกไปหา Cloudflare เอง และได้ HTTPS ฟรี (เบราว์เซอร์ต้องใช้ https/wss)

ต้องมี: บัญชี Cloudflare (ฟรี) และโดเมนที่ใช้ DNS ของ Cloudflare, เครื่อง server ที่ติดตั้ง Docker (Linux: Docker Engine, Windows: Docker Desktop)

1. **สร้าง tunnel:** Cloudflare dashboard → Zero Trust → Networks → Tunnels → Create a tunnel → Cloudflared แล้วคัดลอก token (ตัวยาว ๆ หลัง `--token` ในคำสั่งตัวอย่าง)
2. **ตั้ง public hostname** ของ tunnel: เช่น `sonview.โดเมนของคุณ` → Service: `HTTP` → URL: `sonview:8080`
3. **บนเครื่อง server:**
   ```bash
   git clone <repo นี้> sonview && cd sonview/deploy
   cp .env.example .env      # ใส่ TUNNEL_TOKEN
   docker compose up -d --build
   ```
4. **ตรวจ:** เปิด `https://sonview.โดเมนของคุณ/healthz` ต้องได้ `ok` แล้วเปิด `https://sonview.โดเมนของคุณ` ต้องเห็นหน้าใส่รหัส
5. **build แอปให้ชี้ไปที่เซิร์ฟเวอร์นี้** แล้วติดตั้ง APK ลงมือถือ:
   ```powershell
   cd android
   .\gradlew.bat assembleDebug -Psonview.server=wss://sonview.โดเมนของคุณ/ws
   ```

อัปเดตเซิร์ฟเวอร์ทีหลัง: `git pull && docker compose up -d --build` ในโฟลเดอร์ `deploy`

ไม่ใช้ Docker ก็ได้: รัน `npm start` ในโฟลเดอร์ `server` (ตั้ง `TRUST_PROXY_HEADER=cf-connecting-ip`), ติดตั้ง cloudflared แล้วรัน `cloudflared service install <token>` และตั้ง public hostname เป็น `http://localhost:8080`

**TURN:** tunnel ส่งต่อได้แค่ HTTP/WebSocket ไม่รองรับ TURN (ต้องใช้ UDP) ปกติภาพวิ่งตรงมือถือ↔คอมได้ด้วย STUN อย่างเดียว ถ้าเจอกรณีต่อติดแต่ภาพไม่ขึ้น (มักเป็นเน็ตมือถือบางค่าย) ต้องหาบริการ TURN ที่ให้ username/credential แบบคงที่ แล้วใส่ใน `ICE_SERVERS` ในไฟล์ `deploy/.env` (บริการที่ออก credential แบบหมดอายุเร็วยังใช้ไม่ได้ ต้องเพิ่มโค้ดก่อน)

## สร้างแอป Android

เปิดโฟลเดอร์ `android/` ใน Android Studio แล้วกด Run หรือใช้คำสั่ง:

```bash
cd android
./gradlew assembleDebug -Psonview.server=wss://your-server.example.com/ws
# ไฟล์ APK: app/build/outputs/apk/debug/app-debug.apk
```

ต้องมี JDK 17 ขึ้นไป (ใช้ JDK ที่มากับ Android Studio ได้) และ Android SDK (ถ้า build จากคำสั่ง ให้มีไฟล์ `android/local.properties` ที่มี `sdk.dir=...` หรือตั้ง `ANDROID_HOME`) ครั้งแรกจะดาวน์โหลด Gradle 9.6 และ Android SDK Platform 35 ให้เอง

บน Windows (PowerShell) ใช้ JDK ของ Android Studio:

```powershell
cd android
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"   # หรือที่ที่ติดตั้ง Android Studio ไว้
.\gradlew.bat assembleDebug
```

ค่าเริ่มต้นของ `sonview.server` คือ `ws://10.0.2.2:8080/ws` (เซิร์ฟเวอร์บนคอมเครื่องเดียวกัน เมื่อรันในอีมูเลเตอร์)

ครั้งแรกที่เปิดแอป จะมีหน้าแนะนำการตั้งค่า 4 ขั้น (เปิดดูใหม่ได้จากปุ่ม **วิธีตั้งค่า**):
1. SonView คืออะไร และเรื่องการขออนุญาต
2. เปิดการแจ้งเตือน: ใช้แสดงรหัส และถามเมื่อมีคอมขอเชื่อมต่อขณะอยู่ในแอปอื่น
3. ให้คอมควบคุมได้: เลือก SonView ในหน้า Accessibility แล้วเปิดสวิตช์ (ทำครั้งเดียว)
   ถ้าติดตั้งจากไฟล์ APK บน Android 13+ แล้วสวิตช์กดไม่ได้: ตั้งค่า → แอป → SonView → ⋮ → "อนุญาตการตั้งค่าที่จำกัด"
4. วิธีเชื่อมต่อจากคอม

กด **เปิดใช้งาน** แล้วกด "เริ่มเลย" ที่หน้าต่างขออนุญาตแชร์จอ (Android ถามทุกครั้งที่เริ่มแชร์ ระบบบังคับ)

### การอนุญาตคอม

- คอมที่ใส่รหัสถูกจะยังเข้าไม่ได้ จนกว่าจะกด **อนุญาต** บนมือถือ ถ้าไม่มีใครตอบภายใน 1 นาทีจะถือว่าปฏิเสธ ตอบได้ 3 ทาง:
  - หน้าต่างเด้งทับแอปที่เปิดอยู่ (Android ยอมให้เด้งเมื่อเปิด "ให้คอมควบคุมได้" ไว้แล้วเท่านั้น)
  - ปุ่ม อนุญาต/ไม่อนุญาต ในการแจ้งเตือน "SonView กำลังแชร์หน้าจอ" (Android 15 ขึ้นไปซ่อนเนื้อหาการแจ้งเตือนอื่นระหว่างแชร์ทั้งจอ แต่ไม่ซ่อนอันนี้)
  - เปิดแอป SonView: จะขึ้นหน้าต่างถามทันที
- ติ๊ก **จำคอมเครื่องนี้** แล้วคอมเครื่องนั้น (เบราว์เซอร์นั้น) จะเชื่อมต่อได้ทันทีในครั้งต่อไป ดูหรือลบได้ที่ปุ่ม **คอมที่จำไว้** ในหน้าหลัก
- เบราว์เซอร์แต่ละตัวมีรหัสประจำเครื่องแบบสุ่มเก็บไว้ใน localStorage ถ้าล้างข้อมูลเว็บ มือถือจะถามใหม่
- การกดปฏิเสธนับเป็นการเดารหัสผิด 1 ครั้ง จึงส่งคำขอรบกวนมือถือรัว ๆ ไม่ได้

## สถานะ / แผน

- [x] เฟส 1: ดูจอมือถือจากเว็บข้ามอินเทอร์เน็ต
- [x] เฟส 2 (เบื้องต้น): แตะ, กดค้าง, ปัด, เลื่อน, Back/Home/Recents, พิมพ์, วางข้อความ
- [x] เฟส 3: กดยืนยันบนมือถือก่อนให้คอมใหม่เข้า, จำคอมที่เชื่อถือได้, หน้าแนะนำการตั้งค่าครั้งแรก
- [ ] เฟส 4: เสียง, คลิปบอร์ดสองทาง, ส่งไฟล์, โปรแกรม Windows (.exe)

ข้อควรรู้: รหัสของมือถือแต่ละเครื่องคงที่ แต่การมีรหัสอย่างเดียวเข้าไม่ได้ ต้องให้มือถือกดอนุญาต (หรือเป็นคอมที่จำไว้แล้ว) เวอร์ชันนี้ใช้กับแอปมือถือรุ่นก่อนเฟส 3 ไม่ได้ (คอมจะรอจนหมดเวลา) ต้องอัปเดตแอปด้วย
