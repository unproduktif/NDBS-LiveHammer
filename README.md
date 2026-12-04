# NDBS LiveHammer — Aplikasi Lelang Daring Real-Time

Aplikasi desktop Java Swing dengan satu server lelang. Admin bisa membuka beberapa barang sekaligus; satu peserta dapat menawar di semuanya dengan satu akun. Harga, waktu, dan hasil akhir ditentukan server. Klien hanya memerlukan aplikasi dan koneksi ke server; **database hanya ada di laptop server**.

## Menjalankan di Windows

Pasang **JDK 17 atau lebih baru**. `java -version` dan `javac -version` harus bisa dijalankan. Buka PowerShell di folder yang berisi `livehammer.ps1`. Gunakan versi aplikasi yang sama pada semua perangkat.

| Terminal | Perintah |
|---|---|
| 1 — server, biarkan berjalan | `powershell -ExecutionPolicy Bypass -File .\livehammer.ps1 server` |
| 2 — admin | `powershell -ExecutionPolicy Bypass -File .\livehammer.ps1 admin` |
| 3 — bidder | `powershell -ExecutionPolicy Bypass -File .\livehammer.ps1 bidder` |
| 4 — bidder kedua | Jalankan perintah `bidder` lagi, dengan nama akun berbeda. |

- Skrip mengompilasi source secara otomatis. Untuk kompilasi saja gunakan mode `build`. Server dan mode `qa` membutuhkan driver `lib/sqlite-jdbc-3.50.3.0.jar`; bila belum ada, skrip mengunduhnya dari Maven Central dan memverifikasi SHA-256. Klien tidak memerlukan driver maupun akses internet untuk lelang LAN.
- Server meminta password admin saat mulai jika `LIVEHAMMER_ADMIN_PASSWORD` belum diatur. Masukkan password yang sama pada GUI admin. Akun bidder dibuat pada login pertama; gunakan nama dan password yang sama (minimal 6 karakter) pada login berikutnya. Satu akun hanya boleh aktif pada satu koneksi.
- Pada satu laptop gunakan `127.0.0.1`. Pada beberapa laptop, hubungkan ke LAN/Wi-Fi yang sama. Jalankan `ipconfig` di server dan masukkan **alamat IPv4 server** pada dialog admin/bidder. Jangan gunakan `127.0.0.1` pada laptop lain.
- Izinkan koneksi masuk **TCP 7777** ke server pada profil jaringan privat. Server mengirim UDP dari **port 9999** ke port dinamis yang didaftarkan setiap klien. Izinkan aplikasi Java menerima UDP pada laptop klien. Jika TCP lancar tetapi UDP terhalang firewall/NAT, klien memperkirakan hitung mundur dari pembaruan TCP; hasil resmi tetap datang melalui TCP.
- Default database: `livehammer.db` di folder skrip. Empat barang contoh diisi ketika katalog masih kosong. Untuk database demo terpisah: `powershell -ExecutionPolicy Bypass -File .\livehammer.ps1 server -Database .\demo.db`. Simpan di disk lokal server, bukan folder berbagi antarklien. Hentikan server dengan `Ctrl+C`; menjalankannya lagi memakai database yang sama akan memulihkan hasil serta memproses lelang yang habis saat server mati.

### Mencoba alur lelang

1. Admin: pilih barang A, klik **Buka lelang**. Ulangi untuk B tanpa menutup A. Untuk barang baru, isi tab **+ Tambah barang**; foto boleh dari file atau URL langsung HTTP(S). Batas: 8 MiB, 16 megapiksel sebelum diperkecil.
2. Bidder: pilih A dan klik nominal minimum, lalu pilih B dan tawar lagi. Pilihan katalog menentukan sasaran setiap tombol bid. Filter **Lelang Saya** menampilkan barang yang pernah ditawar dan posisi peserta.
3. Bid sah pada 10 detik terakhir menambah 10 detik **hanya untuk barang tersebut**. Saat waktu habis atau admin mengetuk palu, barang `SOLD` hanya jika ada bid dan harga cadangan tercapai (atau tidak ditetapkan). Tanpa bid, hasilnya `UNSOLD`.
4. Admin: klik **Ekspor CSV** untuk mengunduh seluruh katalog pada saat ekspor. Kolom pemenang hanya diisi untuk barang `SOLD`.

### TLS untuk koneksi TCP melalui jaringan tidak tepercaya

Mode default adalah **TCP tanpa enkripsi untuk demo LAN tepercaya**. Untuk penggunaan lewat internet, gunakan `-Tls` pada **server dan semua klien**. Alamat server harus dapat dijangkau klien; TLS tidak mengubah firewall, NAT, atau rute jaringan.

Contoh sertifikat demo untuk IP server `192.168.1.10` (ganti dengan alamat sesungguhnya; gunakan `SAN=dns:nama.host` jika memakai hostname). Jalankan di laptop server; `keytool` tersedia bersama JDK:

```powershell
keytool -genkeypair -alias livehammer -keyalg RSA -keysize 3072 -validity 365 -storetype PKCS12 -keystore server.p12 -dname "CN=LiveHammer" -ext "SAN=ip:192.168.1.10"
keytool -exportcert -rfc -alias livehammer -keystore server.p12 -file livehammer.crt
```

Bagikan **sertifikat publik `livehammer.crt` saja** kepada perangkat klien melalui saluran yang dikenal. Pada setiap klien, impor sertifikat tersebut:

```powershell
keytool -importcert -alias livehammer -file livehammer.crt -keystore client-trust.p12 -storetype PKCS12
```

```powershell
# Server
powershell -ExecutionPolicy Bypass -File .\livehammer.ps1 server -Tls -CertificateStore .\server.p12
# Klien (ganti admin dengan bidder untuk peserta)
powershell -ExecutionPolicy Bypass -File .\livehammer.ps1 admin -Tls -CertificateStore .\client-trust.p12
```

Skrip meminta password penyimpanan sertifikat jika `LIVEHAMMER_STORE_PASSWORD` belum diatur. Password ini berbeda fungsinya dari password akun admin. Klien memverifikasi kepercayaan sertifikat **dan** IP/hostname. UDP hanya membawa ID barang, versi, dan detik tersisa.

## Hubungan dengan [modul praktikum](https://ramads.github.io/mk/prognet/)

| Modul | Penerapan |
|---|---|
| 1 — Stream I/O | Pesan UTF-8 melalui stream TCP, baca/kompres foto, ekspor CSV. |
| 2 — URL & URLConnection | `ImageUtil.urlToBase64()` mengambil foto HTTP(S) dari GUI admin dengan timeout dan batas ukuran. |
| 3 — Thread & Multithreading | Thread pool server, penjadwal timer, listener TCP/UDP, serta `SwingWorker` untuk pekerjaan lambat. |
| 4 — Sinkronisasi Thread | Server mengurutkan transaksi dan antrean notifikasi; perubahan GUI berjalan pada Swing event-dispatch thread. |
| 5 — Socket TCP/IP | Login, katalog, bid, riwayat, dan pengumuman hasil; mendukung TLS. |
| 6 — Socket UDP | `DatagramSocket` mengirim hitung mundur per barang; klien mengabaikan tick versi lama atau barang yang sudah ditutup. |

SQLite melengkapi modul: `auction_items` menyimpan keadaan lelang, `bids` menyimpan riwayat berurutan, `users` menyimpan identitas peserta dan hash password bersalt, `item_images` memisahkan foto dari katalog, dan `add_requests` mencegah duplikasi ketika form yang sama dikirim ulang setelah konfirmasi terputus. WAL, indeks, transaksi bid atomik, dan pengiriman perubahan per barang menjaga jalur bid tetap kecil. Tidak ada penulisan database setiap detik.

## Uji QA

```powershell
powershell -ExecutionPolicy Bypass -File .\livehammer.ps1 qa
```

`qa/AuctionQA.java` menyalakan server sungguhan menggunakan port, sertifikat, dan database sementara. Ia menguji login, URL foto, transaksi bersamaan, rollback ketika SQLite gagal memperbarui harga, penutupan manual dan otomatis, pemulihan, dan TLS. Pada desktop ia juga membuka GUI admin dan bidder, menekan tombol bid, memeriksa data CSV dan memverifikasi bahwa pilihan serta draf nominal bertahan saat barang lain berubah. Bagian GUI dilewati pada lingkungan headless.

**Yang masih perlu diuji sebelum presentasi:** jalankan di dua atau tiga laptop pada Wi-Fi demo, buat satu peserta putus koneksi ketika sedang menawar, lalu cocokkan status, riwayat, dan hasil pada kedua layar setelah tersambung kembali. Uji juga tampilan pada resolusi dan skala layar proyektor yang dipakai.
