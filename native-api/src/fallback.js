// Web fallback untuk link share /prst?user=<username>/<35 acak>.
// Kalau aplikasi terpasang, App Links membuka aplikasi langsung dan halaman
// ini tidak tampil. Kalau tidak, halaman ini yang menyambut: preview preset,
// tombol buka aplikasi, unduh aplikasi, dan detail preset dari API publik.

export const esc = (s) =>
  String(s ?? "")
    .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;").replace(/'/g, "&#39;");

export function sharePage({ origin, username, code, meta, downloadUrl }) {
  const title = meta?.title ? `${meta.title} · Preset YouMotion` : "Preset YouMotion";
  const desc = meta
    ? `Preset Alight Motion "${meta.title}" dari @${username}. Buka di aplikasi YouMotion untuk langsung memakai preset ini.`
    : "Seseorang membagikan preset Alight Motion lewat YouMotion. Buka di aplikasi untuk langsung memakainya.";
  const shareUrl = `${origin}/prst?user=${encodeURIComponent(username)}/${encodeURIComponent(code)}`;
  const thumb = meta?.thumb && /^https:\/\//.test(meta.thumb) ? meta.thumb : `${origin}/logo.png`;
  const found = !!meta;
  return `<!doctype html>
<html lang="id">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(title)}</title>
<meta name="description" content="${esc(desc)}">
<link rel="canonical" href="${esc(shareUrl)}">
<meta property="og:type" content="website">
<meta property="og:site_name" content="YouMotion">
<meta property="og:title" content="${esc(title)}">
<meta property="og:description" content="${esc(desc)}">
<meta property="og:url" content="${esc(shareUrl)}">
<meta property="og:image" content="${esc(thumb)}">
<meta name="twitter:card" content="summary_large_image">
<meta name="theme-color" content="#07120c">
<link rel="icon" href="/logo.png">
<style>
*{box-sizing:border-box}body{margin:0;min-height:100vh;font-family:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;
background:radial-gradient(900px 500px at 50% -10%,#14532d 0%,#07120c 55%);color:#eafff1;
display:flex;align-items:center;justify-content:center;padding:20px}
.card{width:min(440px,100%);background:rgba(13,32,22,.92);border:1px solid #1f4d33;border-radius:28px;
padding:22px;box-shadow:0 24px 60px rgba(0,0,0,.5)}
.brand{display:flex;align-items:center;gap:10px;font-weight:800;font-size:19px;margin-bottom:16px}
.brand img{width:36px;height:36px;border-radius:10px}
.thumb{width:100%;aspect-ratio:4/5;object-fit:cover;border-radius:20px;background:#0a1a10;display:block}
h1{font-size:21px;line-height:1.3;margin:16px 0 6px}
.creator{color:#8cd99f;font-weight:700;margin:0 0 8px}
.sub{color:#b7d3c0;font-size:14px;line-height:1.55;margin:0 0 18px}
.btn{display:block;text-align:center;text-decoration:none;font-weight:800;border-radius:99px;
padding:15px 18px;margin-top:10px;font-size:15px}
.primary{background:linear-gradient(135deg,#2f9e62,#57c785);color:#04140a}
.ghost{background:transparent;color:#eafff1;border:1px solid #2c5f42}
.btn[aria-disabled="true"]{opacity:.45;pointer-events:none}
.detail{display:none;margin-top:16px;background:#08170e;border:1px solid #1f4d33;border-radius:16px;
padding:14px;font-size:13px;line-height:1.6;color:#cfe9d8;white-space:pre-wrap;word-break:break-word}
.foot{margin-top:16px;font-size:12px;color:#7fa58c;text-align:center;line-height:1.5}
</style>
</head>
<body>
<main class="card">
  <div class="brand"><img src="/logo.png" alt="">YouMotion</div>
  ${found && meta.thumb ? `<img class="thumb" src="${esc(thumb)}" alt="Thumbnail preset">` : ""}
  <h1>${found ? esc(meta.title) : "Preset tidak ditemukan"}</h1>
  <p class="creator">@${esc(username)}${found && meta.creator ? ` · ${esc(meta.creator)}` : ""}</p>
  <p class="sub">${found
    ? "Preset ini dibagikan lewat YouMotion. Buka di aplikasi untuk langsung mengimport XML + medianya, ganti foto, lalu export."
    : "Link share ini tidak ditemukan, sudah dicabut, atau kedaluwarsa. Minta link baru ke yang membagikan."}</p>
  ${found ? `<a class="btn primary" href="${esc(shareUrl)}">Buka di Aplikasi YouMotion</a>` : ""}
  ${downloadUrl
    ? `<a class="btn ghost" href="${esc(downloadUrl)}">Unduh Aplikasi YouMotion</a>`
    : `<a class="btn ghost" aria-disabled="true">Unduh Aplikasi (segera)</a>`}
  ${found ? `<button class="btn ghost" id="detailBtn" style="width:100%;cursor:pointer;font:inherit">Lihat Detail Preset</button>
  <div class="detail" id="detail"></div>` : ""}
  <p class="foot">YouMotion — player &amp; finder preset Alight Motion.<br>Link share aman: hanya yang punya link yang bisa membuka preset ini.</p>
</main>
<script>
const btn=document.getElementById('detailBtn');
if(btn){btn.addEventListener('click',async()=>{
  const box=document.getElementById('detail');box.style.display='block';box.textContent='Mengambil detail preset…';
  try{
    const r=await fetch(${JSON.stringify(`/v1/share/${encodeURIComponent(username)}/${encodeURIComponent(code)}`)});
    const j=await r.json();
    if(!r.ok||!j.ok)throw new Error(j.error||'Preset tidak bisa diambil.');
    const mediaCount=j.media?Object.keys(j.media).length:0;
    box.textContent='Judul: '+(j.title||'-')+'\\nKreator: '+(j.creator||'-')+
      '\\nXML preset: '+((j.xml||'').length.toLocaleString('id-ID'))+' karakter'+
      '\\nFile media: '+mediaCount+'\\nDibagikan oleh: @'+(j.username||${JSON.stringify(username)})+
      '\\n\\nImport paling enak lewat aplikasi YouMotion: XML + media otomatis masuk library.';
  }catch(e){box.textContent='Gagal mengambil detail: '+e.message;}
});}
</script>
</body>
</html>`;
}

export function simplePage({ title, heading, body, buttonText, buttonUrl }) {
  return `<!doctype html>
<html lang="id"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${esc(title)} · YouMotion</title><meta name="theme-color" content="#07120c">
<link rel="icon" href="/logo.png">
<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
background:radial-gradient(900px 500px at 50% -10%,#14532d 0%,#07120c 55%);color:#eafff1;
font-family:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;padding:20px}
.card{width:min(420px,100%);background:rgba(13,32,22,.92);border:1px solid #1f4d33;border-radius:28px;padding:28px;text-align:center}
h1{font-size:21px;margin:0 0 10px}p{color:#b7d3c0;line-height:1.6;font-size:14px}
a{display:inline-block;margin-top:14px;background:linear-gradient(135deg,#2f9e62,#57c785);color:#04140a;
font-weight:800;text-decoration:none;padding:13px 24px;border-radius:99px}</style></head>
<body><main class="card"><h1>${esc(heading)}</h1><p>${esc(body)}</p>
${buttonUrl ? `<a href="${esc(buttonUrl)}">${esc(buttonText || "Lanjut")}</a>` : ""}
</main></body></html>`;
}

export function verifyConfirmPage({ origin, token }) {
  return `<!doctype html>
<html lang="id"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Verifikasi email · YouMotion</title><meta name="theme-color" content="#07120c">
<link rel="icon" href="/logo.png">
<style>body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;
background:radial-gradient(900px 500px at 50% -10%,#14532d 0%,#07120c 55%);color:#eafff1;
font-family:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;padding:20px}
.card{width:min(420px,100%);background:rgba(13,32,22,.92);border:1px solid #1f4d33;border-radius:28px;padding:28px;text-align:center}
h1{font-size:21px;margin:0 0 10px}p{color:#b7d3c0;line-height:1.6;font-size:14px}
button{margin-top:14px;background:linear-gradient(135deg,#2f9e62,#57c785);color:#04140a;border:0;cursor:pointer;
font-weight:800;font-size:15px;padding:13px 24px;border-radius:99px}</style></head>
<body><main class="card"><h1>Verifikasi email YouMotion</h1>
<p>Satu ketukan lagi untuk mengaktifkan akun kamu. Setelah ini, kembali ke aplikasi lalu login dengan email + password.</p>
<form method="post" action="${esc(origin)}/v1/auth/verify-email">
<input type="hidden" name="token" value="${esc(token)}">
<button type="submit">Verifikasi Email Saya</button>
</form></main></body></html>`;
}
