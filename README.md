# Widget Skrip

Aplikasi Android: tempel skrip JavaScript dari AI mana saja, jadi widget homescreen native (Jetpack Glance). Tanpa AI bawaan, tanpa backend.

## Cara pakai
1. Push folder ini ke repo GitHub. Workflow `.github/workflows/build.yml` membangun APK debug + menjalankan unit test, hasilnya di tab Actions > Artifacts (`widget-skrip-debug`).
2. Install APK, buka aplikasi, Salin template, berikan ke AI beserta permintaanmu.
3. Tempel skrip hasil AI di "Buat widget", Validasi, setujui secret bila ada, Simpan.
4. "Pasang ke layar utama" di halaman detail, atau tambah lewat menu widget Android lalu pilih dari pustaka.

## Yang sudah diimplementasikan
- JavaScriptEngine: isolate baru per evaluasi, timeout 1 detik, skrip hanya menerima `ctx`.
- Siklus refresh: requests maksimal 3 putaran / 10 request, cache dipertahankan bila gagal total, `onNewDay` saat ganti hari, WorkManager mengikuti `refreshMinutes` (minimal 15).
- Semua node skema v2: column, row, box, list, grid, text, button, image, checkbox, switch, radio, progress, clock (TextClock), timer (Chronometer), spacer, divider, canvas (Bitmap, gradasi, bayangan, path SVG).
- Efek: open_url (selalu konfirmasi), open_app, notify (AlarmManager), copy, share, input (dialog), request, refresh. Efek sensitif hanya dari ketukan.
- Keamanan: hanya HTTPS, IP lokal/privat ditolak termasuk redirect, secret terenkripsi Keystore dan hanya dikirim ke host-nya, batas balasan 1 MB / timeout 15 detik, persetujuan secret sebelum aktif, domain yang pernah diakses tampil di detail.
- CRUD pustaka widget (Room), satu widget bisa dipasang berkali-kali, edit mempertahankan state, Reset data, hapus bersih.
- Setara widget Claude: target Bagikan + pemroses teks (maks 500 karakter) ke `onShare`, ketuk lagi untuk `confirm`, ketuk area kosong membuka detail, resize, galeri contoh (Tugas Harian, Penghitung Air, Jam dan Baterai).
- Template `assets/template-widget.md` bisa disalin/diunduh. Error punya tombol "Salin untuk AI".
- Unit test: parser/validator node, penggantian secret, pencocokan host secret.

## Belum teruji
Build dan widget di homescreen belum pernah dijalankan (build hanya lewat GitHub Actions). JavaScriptEngine butuh WebView versi baru di HP; aplikasi menampilkan peringatan bila tidak didukung.
