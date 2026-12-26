// Email transaksional lewat Resend API. Domain pengirim harus sudah
// diverifikasi di Resend (DNS SPF/DKIM di Cloudflare) — menunggu Yamzz.
// Tanpa RESEND_API_KEY/MAIL_FROM, pengiriman gagal tertutup (throw),
// register/reset tidak diam-diam "berhasil" tanpa email terkirim.

export function createResendMailer({ apiKey, from, origin = "https://you-motion.yamzz.tech", fetchImpl = fetch }) {
  async function send({ to, subject, html, text }) {
    if (!apiKey || !from) {
      const err = new Error("mail_not_configured");
      err.code = "mail_not_configured";
      throw err;
    }
    const res = await fetchImpl("https://api.resend.com/emails", {
      method: "POST",
      headers: {
        Authorization: `Bearer ${apiKey}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ from, to: [to], subject, html, text }),
      signal: AbortSignal.timeout(15000),
    });
    if (!res.ok) {
      const err = new Error(`resend_${res.status}`);
      err.code = "mail_send_failed";
      err.status = res.status;
      throw err;
    }
    return res.json().catch(() => ({}));
  }

  const shell = (title, bodyHtml, buttonText, url) => `<!doctype html>
<html lang="id"><body style="margin:0;background:#07120c;font-family:Arial,sans-serif;color:#eafff1">
<div style="max-width:520px;margin:0 auto;padding:32px 20px">
<div style="background:#0d2016;border:1px solid #1f4d33;border-radius:20px;padding:28px">
<h1 style="margin:0 0 12px;font-size:22px">YouMotion</h1>
<h2 style="margin:0 0 12px;font-size:17px;color:#8cd99f">${title}</h2>
${bodyHtml}
<p style="margin:24px 0"><a href="${url}" style="background:#2f9e62;color:#fff;text-decoration:none;padding:13px 22px;border-radius:99px;font-weight:bold;display:inline-block">${buttonText}</a></p>
<p style="font-size:12px;color:#9db8a8;word-break:break-all">Kalau tombol tidak bisa diklik, buka link ini:<br>${url}</p>
<p style="font-size:12px;color:#9db8a8">Kalau kamu tidak merasa meminta email ini, abaikan saja. Jangan bagikan link ini ke siapa pun.</p>
</div></div></body></html>`;

  const esc = (v) => String(v ?? "").replace(/&/g, "&amp;").replace(/</g, "&lt;")
    .replace(/>/g, "&gt;").replace(/"/g, "&quot;");

  return {
    isConfigured: () => Boolean(apiKey && from),
    async sendVerification(to, username, url) {
      return send({
        to,
        subject: "Verifikasi email YouMotion kamu",
        html: shell(
          "Verifikasi email",
          `<p>Halo <b>@${esc(username)}</b>, satu langkah lagi. Klik tombol di bawah untuk mengaktifkan akun YouMotion kamu. Link berlaku 24 jam.</p>`,
          "Verifikasi Email",
          url
        ),
        text: `Halo @${username}, verifikasi email YouMotion kamu (berlaku 24 jam): ${url}`,
      });
    },
    async sendPasswordReset(to, username, url) {
      return send({
        to,
        subject: "Reset password YouMotion",
        html: shell(
          "Reset password",
          `<p>Halo <b>@${esc(username)}</b>, ada permintaan reset password akun YouMotion kamu. Link berlaku 1 jam dan hanya bisa dipakai sekali.</p>`,
          "Reset Password",
          url
        ),
        text: `Halo @${username}, reset password YouMotion (berlaku 1 jam, sekali pakai): ${url}`,
      });
    },
    async sendAlreadyRegistered(to, username) {
      return send({
        to,
        subject: "Email ini sudah terdaftar di YouMotion",
        html: shell(
          "Sudah terdaftar",
          `<p>Email ini sudah terdaftar sebagai <b>@${esc(username)}</b>. Kalau kamu lupa password, pakai menu Lupa Password di aplikasi.</p>`,
          "Buka YouMotion",
          origin.replace(/\/+$/, "") + "/"
        ),
        text: `Email ini sudah terdaftar di YouMotion sebagai @${username}. Pakai menu Lupa Password bila perlu.`,
      });
    },
  };
}
