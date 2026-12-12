# คู่มือเอา SonView ขึ้น Google Play

ข้อมูลนโยบายตรวจสอบเมื่อ 12 ธ.ค. 2026 ควรเช็กหน้า Play Console อีกครั้งตอนส่งจริง เพราะ Google เปลี่ยนบ่อย

ส่วนที่ทำในโค้ดแล้ว:
- target SDK 36 (Android 16) ตามข้อกำหนดของ Play สำหรับแอปใหม่ตั้งแต่ 31 ส.ค. 2026
- build แบบ release เป็นไฟล์ AAB ที่ลงชื่อ (sign) แล้ว, ย่อโค้ด (R8), ห้ามใช้ `ws://` ในตัว release
- หน้าจอแจ้งการใช้ Accessibility (prominent disclosure) มีปุ่ม "ยอมรับ" / "ไม่ยอมรับ" ก่อนพาไปหน้าตั้งค่า
- มือถือต้องกด "อนุญาต" ทุกครั้งที่คอมเครื่องใหม่ขอเชื่อมต่อ (หรือ "อนุญาตเสมอ" เพื่อจำไว้)
- ภาษาอังกฤษเป็นค่าเริ่มต้น และภาษาไทยเมื่อมือถือตั้งเป็นไทย (ผู้ตรวจของ Google อ่านได้)
- นโยบายความเป็นส่วนตัว `web/privacy.html` (ไทย + อังกฤษ) จะอยู่ที่ `https://<เซิร์ฟเวอร์>/privacy.html`
- ข้อความหน้าร้าน: `docs/play/store-listing.md` / ไอคอนและแบนเนอร์: `docs/play/graphics/`

---

## ขั้นที่ 0: สิ่งที่ต้องมีก่อน (สำคัญ)

1. **เซิร์ฟเวอร์ที่มี HTTPS ใช้งานจริง** เช่น `https://sonview.example.com`
   แอปบน Play ต้องต่อกับเซิร์ฟเวอร์จริงผ่าน `wss://` และ Google ต้องใช้ลิงก์นโยบายความเป็นส่วนตัวที่เปิดได้จริง ผู้ตรวจของ Google จะลองใช้แอปด้วย ถ้าต่อเซิร์ฟเวอร์ไม่ได้ แอปจะถูกปฏิเสธ
2. **TURN server** เพื่อให้ใช้ได้ผ่านเน็ตมือถือ (ตั้งค่าใน `ICE_SERVERS` ของเซิร์ฟเวอร์)
3. แก้ `DEVELOPER_NAME` และ `CONTACT_EMAIL` ใน `web/privacy.html` เป็นชื่อและอีเมลของคุณ

---

## ขั้นที่ 1: สมัครบัญชีนักพัฒนา (คุณต้องทำเอง)

1. ไปที่ https://play.google.com/console ใช้บัญชี Google ที่จะใช้ดูแลแอประยะยาว
2. เลือกประเภทบัญชี
   - **ส่วนตัว (Personal):** ง่ายกว่า แต่ต้องทดสอบแบบปิดกับผู้ทดสอบ 12 คน ติดต่อกัน 14 วัน ก่อนขอเปิดให้ทุกคนดาวน์โหลด (ดูขั้นที่ 5)
   - **องค์กร (Organization):** ไม่ต้องทดสอบ 12 คน แต่ต้องมีเลข D-U-N-S ของบริษัท
3. จ่ายค่าสมัคร **25 ดอลลาร์สหรัฐ** ครั้งเดียว ด้วยบัตรเครดิต/เดบิต
4. **ยืนยันตัวตน:** ใช้บัตรประชาชนหรือพาสปอร์ต ชื่อ-ที่อยู่ต้องตรงกับบัตรที่จ่ายเงิน ยืนยันอีเมลและเบอร์โทร และบัญชีส่วนตัวต้องยืนยันว่ามีมือถือ Android จริงผ่านแอป Play Console
   อาจใช้เวลาหลายวัน

---

## ขั้นที่ 2: สร้างกุญแจลงชื่อแอป และ build ไฟล์ AAB

ทำบนคอมที่ติดตั้ง Android Studio แล้ว (ใช้ JDK ที่มากับ Android Studio)

```bat
cd D:\Projects\SonView\android
"C:\Program Files\Android\Android Studio\jbr\bin\keytool" -genkeypair -v -keystore D:\keys\sonview-upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

สร้างไฟล์ `android\keystore.properties` (ไฟล์นี้ไม่ถูก commit ขึ้น git):

```properties
storeFile=D:/keys/sonview-upload.jks
storePassword=รหัสที่ตั้งไว้
keyAlias=upload
keyPassword=รหัสที่ตั้งไว้
```

**สำรองไฟล์ .jks และรหัสผ่านไว้ในที่ปลอดภัย** ถ้าหาย ต้องขอ Google รีเซ็ตกุญแจ

Build:

```bat
gradlew bundleRelease -Psonview.server=wss://sonview.example.com/ws -Psonview.versionCode=1 -Psonview.versionName=1.0.0
```

ไฟล์ที่ได้: `android\app\build\outputs\bundle\release\app-release.aab`
ทุกครั้งที่อัปโหลดเวอร์ชันใหม่ ต้องเพิ่ม `versionCode` (1, 2, 3, ...)

ใช้ **Play App Signing** (ค่าเริ่มต้น): Google เก็บกุญแจจริงไว้ ส่วนไฟล์ .jks ของเราเป็นแค่กุญแจอัปโหลด

---

## ขั้นที่ 3: สร้างแอปใน Play Console และกรอกข้อมูล

**Create app** → ชื่อ SonView, ภาษาหลัก ไทย, ประเภท App, ฟรี

### หน้าร้าน (Store listing)
คัดลอกจาก `docs/play/store-listing.md` ใส่ไอคอน แบนเนอร์ และภาพหน้าจอจากมือถือจริงอย่างน้อย 2 ภาพ

### App content (เมนูนโยบาย) ตอบแบบนี้

| หัวข้อ | คำตอบ |
|---|---|
| Privacy policy | `https://<เซิร์ฟเวอร์>/privacy.html` |
| Ads | ไม่มีโฆษณา (No) |
| App access | "All or some functionality is restricted" แล้วใส่วิธีทดสอบ (ด้านล่าง) |
| Content rating | ตอบแบบสอบถาม: ไม่มีความรุนแรง/เนื้อหาผู้ใหญ่ ผู้ใช้ไม่ได้สื่อสารหรือแชร์เนื้อหากับคนอื่น (ควบคุมเครื่องตัวเองเท่านั้น) |
| Target audience | 18 ปีขึ้นไป (หรือ 13+) ไม่ได้ออกแบบสำหรับเด็ก |
| News app / Government / Financial / Health | ไม่ใช่ |
| Data safety | ดูด้านล่าง |
| Accessibility API declaration | ดูด้านล่าง (ต้องมีวิดีโอ) |
| Foreground service permissions | ดูด้านล่าง (ต้องมีวิดีโอ) |

**วิธีทดสอบสำหรับผู้ตรวจ (App access)** ใส่เป็นภาษาอังกฤษ:
```
No login is needed. SonView needs a computer to connect from.
1. On the phone, open SonView and tap "Start", then accept the screen-capture prompt. A 6-digit code appears.
2. On any computer, open https://<your-server>/ in Chrome or Edge and enter the code.
3. On the phone, tap "Allow" in the dialog or notification. The computer now shows the phone screen.
4. To test control, tap "The computer can only view right now..." in the app, read and accept the disclosure, and turn on "SonView remote control" in Accessibility settings. Clicks on the computer now tap the phone.
```

### Data safety (ร่างคำตอบ ตรวจอีกครั้งก่อนส่ง)

- Does your app collect or share any required user data types? → **Yes**
- Is all data encrypted in transit? → **Yes** (wss/HTTPS และ WebRTC)
- Do you provide a way for users to request data deletion? → แอปไม่มีบัญชีและไม่เก็บข้อมูลหลังเลิกเชื่อมต่อ เลือกตามตัวเลือกที่ Console มีในตอนนั้น และอธิบายว่าข้อมูลถูกลบเมื่อตัดการเชื่อมต่อ
- Data types:
  - **Device or other IDs** (รหัสสุ่มของแอป) → Collected: Yes, Shared: No, **Processed ephemerally: Yes**, Required, Purpose: **App functionality**
- ภาพหน้าจอ **ไม่ต้องประกาศ** เพราะส่งแบบเข้ารหัสปลายทางถึงปลายทาง (WebRTC DTLS-SRTP) ระหว่างมือถือกับคอมของผู้ใช้ ตัวกลางรวมถึงเราอ่านไม่ได้ ตรงตามข้อยกเว้น end-to-end encryption ของ Google
- ข้อมูลที่ Accessibility อ่าน (ข้อความในช่องที่โฟกัส) อยู่บนเครื่องเท่านั้น ไม่ต้องประกาศ

### Accessibility API declaration

- SonView **ไม่ใช่** accessibility tool (ไม่ได้ทำเพื่อผู้พิการเป็นหลัก) → ตอบว่าไม่ใช่
- จุดประสงค์ (Purpose): **App functionality**
- คำอธิบายภาษาอังกฤษ:
```
SonView is a remote-control app for the user's own phone. When the user has started screen sharing in SonView and approved a specific computer on the phone, the AccessibilityService performs the taps, swipes, global actions (Back, Home, Recents) and text input that the user sends from that computer. It reads only the focused editable field, only to insert the typed text. No data obtained through the API is collected, stored or shared, and the service never initiates actions on its own. Without it, the computer can only view the screen.
```
- Personal or sensitive data collected/shared via the API? → **No**
- **วิดีโอ** (อัปโหลด YouTube แบบไม่เป็นสาธารณะ Unlisted แล้วใส่ลิงก์) ถ่ายหน้าจอมือถือต่อเนื่องตามลำดับนี้:
  1. เปิดแอป กด "เปิดใช้งาน" ยอมรับการแชร์จอ
  2. กดปุ่ม "ตอนนี้คอมดูจอได้อย่างเดียว…" หน้าแจ้งข้อมูลขึ้น **เลื่อนช้าๆ ให้เห็นข้อความครบ**
  3. กด **"ไม่ยอมรับ"** (แสดงทางเลือกไม่ยินยอม) แล้วกดปุ่มเดิมอีกครั้งให้หน้าแจ้งข้อมูลขึ้นใหม่
  4. กด **"ยอมรับและไปที่การตั้งค่า"** → เลือก SonView → เปิดสวิตช์
  5. บนคอม ใส่รหัส → บนมือถือกด "อนุญาต" → แสดงการคลิกและพิมพ์จากคอม
  แนะนำให้ตั้งภาษามือถือเป็น English ตอนถ่าย หรือใส่คำบรรยายภาษาอังกฤษ

### Foreground service permissions

- ประเภท: **Media projection**
- คำอธิบาย:
```
SonView shares the phone screen with a computer the user approved. The user starts sharing by tapping "Start" and accepting Android's screen-capture prompt. A persistent notification with a Stop action is shown the whole time. Sharing must continue while the user switches to other apps, so it runs as a mediaProjection foreground service.
```
- วิดีโอ: กด "เปิดใช้งาน" → ยอมรับ → ออกไปหน้าหลัก ดึงแถบแจ้งเตือนลงให้เห็นการแจ้งเตือน SonView → แสดงจอมือถือบนคอม → กด "หยุดใช้งาน" ในการแจ้งเตือน

---

## ขั้นที่ 4: ทดสอบภายใน (Internal testing) แนะนำให้ทำก่อน

Testing → Internal testing → Create release → อัปโหลด `app-release.aab` → เพิ่มอีเมลของคุณเป็นผู้ทดสอบ → ติดตั้งจากลิงก์ทดสอบบนมือถือ แล้วลองใช้กับเซิร์ฟเวอร์จริง

## ขั้นที่ 5: ทดสอบแบบปิด 12 คน 14 วัน (บัญชีส่วนตัวเท่านั้น)

บัญชีส่วนตัวที่สร้างหลัง 13 พ.ย. 2023 ต้องมี **ผู้ทดสอบอย่างน้อย 12 คน ที่ opt-in ต่อเนื่องอย่างน้อย 14 วัน** ก่อนขอสิทธิ์ Production

1. Testing → Closed testing → สร้าง track → อัปโหลด AAB
2. เพิ่มผู้ทดสอบ (อีเมล Gmail ของเพื่อน/ครอบครัว 12 คนขึ้นไป หรือ Google Group) แนะนำหา 15–20 คนเผื่อคนถอนตัว
3. ส่งลิงก์ opt-in ให้ทุกคน กดเข้าร่วม และติดตั้งแอป **อย่าให้ใครกดออกก่อนครบ 14 วัน** (ถ้าออกแล้วเข้าใหม่ จะนับวันใหม่)
4. ครบ 14 วัน → Dashboard → **Apply for production** ตอบคำถามเรื่องการทดสอบ

## ขั้นที่ 6: เผยแพร่จริง

Production → Create release → อัปโหลด AAB (versionCode ใหม่) → เลือกประเทศ (เช่น ไทย) → Send for review
การตรวจครั้งแรกมักใช้เวลาหลายวันถึง 1–2 สัปดาห์ แอปที่ใช้ Accessibility อาจถูกถามเพิ่มเติม ถ้าถูกปฏิเสธ Google จะบอกเหตุผล ส่งกลับมาให้ผมช่วยแก้ได้

---

## ความเสี่ยงที่ควรรู้

- Google เข้มงวดกับแอปที่ใช้ Accessibility API ที่ไม่ใช่เพื่อผู้พิการ แอปแบบรีโมตควบคุมเครื่องตัวเองยังทำได้ (มีแอปลักษณะนี้บน Play หลายตัว) แต่ต้องประกาศตรงตามจริงและวิดีโอต้องครบ
- ห้ามเพิ่มฟีเจอร์ที่ทำให้ Accessibility ทำงานเองโดยอัตโนมัติ (เช่น AI กดเอง) โดยไม่แจ้ง Google เพราะผิดนโยบาย
- ทุกครั้งที่เปลี่ยนการใช้ Accessibility หรือข้อมูลที่เก็บ ต้องอัปเดตแบบฟอร์มใน Play Console

## แหล่งข้อมูล
- Target API: https://support.google.com/googleplay/android-developer/answer/11926878
- Accessibility API policy: https://support.google.com/googleplay/android-developer/answer/10964491
- ทดสอบ 12 คน 14 วัน: https://support.google.com/googleplay/android-developer/answer/14151465
- Data safety: https://support.google.com/googleplay/android-developer/answer/10787469
