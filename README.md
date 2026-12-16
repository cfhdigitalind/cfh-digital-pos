# CFH DIGITAL POS

Aplikasi kasir digital CFH DIGITAL untuk mengelola produk, transaksi, dan akun pengguna.

## Deploy ke Cloudflare Workers

1. Pasang Node.js dan Wrangler: `npm install -g wrangler`.
2. Login: `wrangler login`.
3. Pastikan database D1 bernama `cfh-digital-pos` tersedia dan binding `DB` digunakan.
4. Atur secret yang dibutuhkan melalui dashboard Cloudflare atau `wrangler secret put OWNER_SETUP_KEY`.
5. Deploy: `wrangler deploy`.

## Catatan

- Jangan menyimpan secret atau kata sandi di GitHub.
- Worker produksi tetap menggunakan binding dan secret yang dikelola di Cloudflare.
- Pembayaran QRIS di aplikasi adalah pilihan metode; kasir wajib memverifikasi pembayaran secara manual sebelum konfirmasi.
