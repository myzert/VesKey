# AGENT.md — Minimalist Tablet Keyboard (Auto-Hide on Physical Keyboard)

## 1. Project Overview
Bangun aplikasi **Input Method Editor (IME) / virtual keyboard** minimalis untuk **tablet Android**. Fokus utama aplikasi adalah efisiensi layar, latensi rendah, tampilan bersih tanpa *bloat*, dan kemampuan **mendeteksi keyboard fisik (USB/Bluetooth) secara real-time** untuk langsung menyembunyikan keyboard virtual.

---

## 2. Core Principles & Design Philosophy
- **Zero Bloat & Ultra-Lightweight:** Tidak ada GIF, stiker, atau telemetri. Sediakan auto-capitalization, auto-correct yang dapat dimatikan, saran kata manual, swipe typing, dan gesture delete dengan spell checker Android. Terjemahan Google memakai permintaan HTTPS ringan tanpa model lokal atau API key; izin internet hanya untuk fitur terjemahan.
- **Tablet-First Ergonomics:** Proporsi tombol menyesuaikan layar lebar (landscape & portrait) tanpa meregangkan tombol secara tidak wajar.
- **Minimalist Aesthetic:** Tampilan flat, kontras jelas, mendukung *Dark Mode* & *Light Mode* mengikuti sistem, dan opsi tanpa animasi berat agar responsif di perangkat spesifikasi rendah.
- **Clean Architecture:** Pisahkan logika input, deteksi perangkat keras, dan rendering UI agar mudah dirawat.

---

## 3. Core Feature: Physical Keyboard Auto-Hide
Ini adalah fitur wajib (prioritas tertinggi). Aplikasi harus berperilaku sebagai berikut:

1. **Deteksi Real-Time:**
   - Pantau status `Configuration.keyboard` dan `InputDevice.getDeviceIds()` untuk mendeteksi keberadaan keyboard fisik (Bluetooth maupun USB OTG).
      - Evaluasi apakah perangkat adalah `KEYBOARD_QWERTY` atau `KEYBOARD_12KEY` (bukan `KEYBOARD_NOKEYS`) serta bukan perangkat virtual/internal dummy.
         - Dengarkan perubahan konfigurasi secara dinamis melalui `onConfigurationChanged()` dan `InputManager.InputDeviceListener` (`onInputDeviceAdded`, `onInputDeviceRemoved`).

         2. **Perilaku Auto-Hide:**
            - Saat keyboard fisik **terhubung**: Keyboard virtual harus **langsung disembunyikan sepenuhnya** (`requestHideSelf(0)` dan override `onEvaluateInputViewShown()` untuk mengembalikan `false` selama kondisi *hard keyboard* aktif).
               - Saat keyboard fisik **terputus**: Keyboard virtual kembali normal dan otomatis muncul saat field teks difokuskan.
                  - Pastikan **tidak ada popup toolbar, floating bar, atau sisa strip kosong** di bagian bawah layar saat keyboard fisik aktif.

                  3. **Edge Case Handling:**
                     - Pastikan `onEvaluateFullscreenMode()` selalu mengembalikan `false` agar layar tidak tertutup penuh.
                        - Sediakan flag/toggle internal sederhana di halaman Settings (opsional/default: `auto_hide_on_physical_keyboard = true`) untuk kasus darurat jika perangkat USB lain salah terdeteksi sebagai keyboard.

                        ---

                        ## 4. Virtual Keyboard Layout & UX (Tablet)
                        - **Layout:** QWERTY standar minimalis (5 baris: angka opsional atau 4 baris kompak + *Shift*, *Backspace*, *Enter*, *Space*, *Tab*, *Arrow Keys* sederhana jika muat).
                        - **Responsivitas:** Gunakan *key repeat* yang mulus pada tombol `Backspace` dan tombol arah saat ditekan tahan. Pastikan *repeat handler* dibersihkan saat `ACTION_UP` / `ACTION_CANCEL` agar tidak terjadi *stuck key*.
                        - **Haptic & Visual Feedback:** Feedback tekan yang instan (perubahan warna background tombol tanpa popup gelembung yang lambat), suara/getaran default mati atau opsional.
                        - **Tanpa Dependensi Berat:** Gunakan View/Canvas native atau layout XML ringan untuk meminimalkan penggunaan RAM.

                        ---

                        ## 5. Technical Guidelines (Android IME Standard)
                        - Extend `InputMethodService` sebagai service utama (Kotlin / Java).
                        - Daftarkan `<service>` di `AndroidManifest.xml` dengan `android.permission.BIND_INPUT_METHOD` dan file metadata `res/xml/method.xml`.
                        - Minta izin internet hanya untuk fitur terjemahan Google; tetap dilarang meminta izin lain yang tidak relevan (`READ_CONTACTS`, `RECORD_AUDIO`, `READ_EXTERNAL_STORAGE`, dll.).
                        - Implementasikan metode kunci berikut:
                          - `onEvaluateInputViewShown(): Boolean` — Cek status hardware keyboard di sini.
                            - `onEvaluateFullscreenMode(): Boolean` — Selalu kembalikan `false` untuk tablet.
                              - `onConfigurationChanged(newConfig: Configuration)` — Tangani connect/disconnect keyboard fisik secara instan.
                                - `onCreateInputView(): View` — Inisialisasi UI keyboard minimalis.
                                - Tangani `currentInputConnection` secara aman (*null-check* sebelum memanggil `commitText`, `deleteSurroundingText`, atau `sendKeyEvent`).

                                ---

                                ## 6. Project Structure Suggestion
                                ```text
                                app/
                                ├── src/main/
                                │   ├── AndroidManifest.xml
                                │   ├── res/
                                │   │   ├── xml/method.xml              # Metadata IME
                                │   │   ├── layout/keyboard_view.xml    # Layout minimalis
                                │   │   └── values/colors.xml           # Palet Light/Dark flat
                                │   └── java/.../
                                │       ├── MinimalKeyboardService.kt   # Inti InputMethodService
                                │       ├── HardwareKeyboardMonitor.kt  # Deteksi USB/BT keyboard
                                │       ├── KeyboardLayoutView.kt       # Rendering & touch handler
                                │       └── SettingsActivity.kt         # Pengaturan minimal (opsional)
                                

## 4. VERIFIKASI HASIL BUILD
    Lakukan verifikasi menyeluruh terhadap implementasi aplikasi keyboard minimalis ini berdasarkan aturan di `AGENT.md`. Jangan hanya mengasumsikan kode bekerja—audit langsung file yang sudah dibuat dan jalankan build/check yang tersedia.

    ### Checklist Audit & Verifikasi:
    1. **Keamanan & Zero-Bloat (`AndroidManifest.xml` & `build.gradle`)**
       - Pastikan izin internet hanya dipakai untuk fitur terjemahan Google; jangan tambahkan `READ_CONTACTS`, `RECORD_AUDIO`, `READ_EXTERNAL_STORAGE`, atau izin lain yang tidak perlu.
          - Pastikan `<service>` IME memiliki `android:permission="android.permission.BIND_INPUT_METHOD"` dan mengarah ke `res/xml/method.xml` yang valid.
             - Pastikan tidak ada dependensi/library berat yang tidak relevan.

             2. **Logika Deteksi Keyboard Fisik (`HardwareKeyboardMonitor` & `InputMethodService`)**
                - Verifikasi apakah deteksi memantau `Configuration.keyboard` (`KEYBOARD_QWERTY` / `KEYBOARD_12KEY`) **dan** `InputDevice` listener (`onInputDeviceAdded` / `onInputDeviceRemoved`) secara real-time.
                   - Pastikan `onEvaluateInputViewShown()` mengembalikan `false` saat keyboard fisik terdeteksi (kecuali toggle override di Settings dimatikan).
                      - Pastikan `requestHideSelf(0)` dipanggil saat `onConfigurationChanged()` atau listener mendeteksi keyboard fisik baru terhubung.
                         - Pastikan `onEvaluateFullscreenMode()` selalu mengembalikan `false` agar layar tablet tidak tertutup penuh.
                            - Pastikan tidak ada sisa toolbar, floating bar, atau strip kosong di bagian bawah layar saat keyboard virtual disembunyikan.

                            3. **Kualitas Kode & Edge Cases**
                               - Cek semua pemanggilan `currentInputConnection` sudah memiliki *null-check* yang aman (mencegah `NullPointerException`).
                                  - Cek apakah *key repeat* pada `Backspace` (dan tombol arah jika ada) dibersihkan saat `ACTION_UP` / `ACTION_CANCEL` agar tidak terjadi *stuck key*.

                                  4. **Build Verification**
                                     - Jalankan perintah build (misalnya `./gradlew assembleDebug` atau setara) untuk memastikan tidak ada error kompilasi, warning kritis, atau resource yang hilang.

                                     ### Format Laporan yang Diminta:
                                     Tampilkan hasil verifikasi dengan format:
                                     - **Status Build:** Berhasil / Gagal (sertakan error jika ada).
                                     - **Status Checklist:** [PASS / FAIL] untuk setiap poin di atas beserta nama file & baris kode yang dicek.
                                     - **Perbaikan yang Diperlukan:** Jika ada yang FAIL, langsung perbaiki kodenya lalu verifikasi ulang.
                                     - **Langkah Uji Manual / ADB:** Berikan perintah singkat (`adb shell ime ...` dan cara menguji/mensimulasikan sambung-putus keyboard fisik).
                                     
