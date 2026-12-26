#!/usr/bin/env python3
"""QA gate YouMotion Native. Tanpa plaintext URL/katalog: katalog disimpan hash.
Subcommand: catalog | corpus | source-scan | apk-strings | sanitize-log | log-gate |
            render-corpus | api-smoke | report
Exit 1 = gate gagal. --report-only = cetak angka saja, exit 0 (untuk audit lokal).
"""
import argparse, hashlib, json, os, re, sys, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]          # youmotion-release/
AND = ROOT / "android"
H = lambda s: hashlib.sha256(s.encode()).hexdigest()

def catalog_hashes():
    full, short = set(), set()
    for line in (AND / "tools/catalog-315.sha256").read_text().splitlines():
        if line and not line.startswith("#"):
            a, b = line.split(); full.add(a); short.add(b)
    return full, short

def supported_effects():
    """Ekstrak set `supported` dari Player.kt (engine lane pemiliknya)."""
    src = (AND / "app/src/main/java/com/youmotion/dev/Player.kt").read_text()
    m = re.search(r"supported\s*=\s*setOf\((.*?)\)", src, re.S)
    return set(re.findall(r'"([^"]+)"', m.group(1))) if m else set()

def registry_keys():
    f = AND / "app/src/main/java/com/youmotion/dev/FxRegistry.kt"
    if not f.exists(): return []
    m = re.search(r"longArrayOf\((.*?)\)", f.read_text(), re.S)
    return [int(x) for x in re.findall(r"(-?\d+)L", m.group(1))] if m else []

def alias_ids():
    f = AND / "app/src/main/java/com/youmotion/dev/FxModel.kt"
    if not f.exists(): return set()
    return set(re.findall(r'"(com\.[a-z0-9.\-_]+)"\s+to\s+"', f.read_text()))

def cmd_catalog(a):
    full, short = catalog_hashes(); sup = supported_effects(); keys = registry_keys()
    sup_in = {s for s in sup if H(s) in short}
    signed_sorted = keys == sorted(keys)
    print(f"katalog_hash={len(full)} registry_keys={len(keys)} distinct={len(set(keys))} "
          f"signed_sorted={signed_sorted} parser_supported={len(sup)} alias={len(alias_ids())}")
    if keys and not signed_sorted:
        print("  BUG: keys tidak urut signed -> LongArray.binarySearch gagal untuk hash negatif")
    ok = len(full) == 315 and len(keys) == 315 and len(set(keys)) == 315 and signed_sorted
    print("GATE katalog-315:", "PASS" if ok else "FAIL")
    return 0 if ok or a.report_only else 1

def xml_files():
    out = []
    for pat in ("player/data/pr/*.xml", "player/data/presets/*.xml", "android/tools/corpus-synthetic.xml"):
        out += sorted(ROOT.glob(pat))
    # dedupe isi identik
    seen, uniq = set(), []
    for f in out:
        h = hashlib.sha256(f.read_bytes()).hexdigest()
        if h not in seen: seen.add(h); uniq.append(f)
    return uniq

def cmd_corpus(a):
    full, short = catalog_hashes(); sup = supported_effects()
    tot_eff = tot_layer = unknown = unsup = 0; per = []
    for f in xml_files():
        x = f.read_text(encoding="utf-8", errors="ignore")
        eff = re.findall(r'<effect[^>]*\bid="([^"]+)"', x)
        layers = len(re.findall(r"<(shape|text|image|video|drawing|embedScene|nullobj|camera|color|audio)\b", x))
        u = [e for e in eff if H(e) not in full and e not in alias_ids()]
        n = [e for e in eff if e.rsplit(".", 1)[-1] not in sup]
        tot_eff += len(eff); tot_layer += layers; unknown += len(u); unsup += len(n)
        per.append((f.name, layers, len(eff), len(set(eff)), len(n)))
    for r in per: print(f"  {r[0]} layers={r[1]} effects={r[2]} uniq={r[3]} unsupported={r[4]}")
    print(f"corpus file_unik={len(per)} layers={tot_layer} effect_instances={tot_eff} "
          f"di_luar_katalog+alias={unknown} di_luar_parser_supported30={unsup} (warning parser, bukan gate)")
    ok = unknown == 0 and len(per) > 0
    print("GATE corpus:", "PASS" if ok else "FAIL")
    return 0 if ok or a.report_only else 1

SECRET_RE = re.compile(r"(service_role|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|"
                       r"sk-[A-Za-z0-9]{20,}|-----BEGIN [A-Z ]*PRIVATE KEY|AKIA[0-9A-Z]{16}|"
                       r"re_[A-Za-z0-9]{20,}|sbp_[A-Za-z0-9]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|"
                       r"eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,})")
URL_RE = re.compile(r"https?://[^\s\"'<>]+")
# host publik yang boleh plaintext (bukan backend/upstream)
URL_ALLOW = ("schemas.android.com", "services.gradle.org", "dl.google.com",
             "github.com", "www.w3.org", "apache.org", "kotlinlang.org",
             "developer.android.com", "square.github.io", "creativecommons.org",
             "fonts.googleapis.com", "fonts.gstatic.com", "www.google.com",
             "issuetracker.google.com", "source.android.com", "android.googlesource.com",
             "goo.gle", "youtrack.jetbrains.com", "ns.adobe.com", "aomedia.org",
             "developer.apple.com", "publicsuffix.org", "mozilla.org")
# backend/upstream TIDAK BOLEH plaintext walau host-nya kebetulan ter-allow
URL_DENY = ("yamzz", "supabase", "alightcreative", "alightmotion", "tiktok",
            "preset-am", "zervida", "amfinder", "service_role")

def _url_host(u):
    rest = u.split("://", 1)[-1]
    return re.split(r"[/?#:]", rest, 1)[0].lower()

def scan_text(text, label, allow_template=False):
    """URL backend plaintext = hit. Host dicek persis (bukan substring di
    path: https://evil/schemas.android.com tidak lolos). Template Kotlin
    https://$host/... hanya diizinkan di source-scan, bukan di APK.
    Satu-satunya URL backend yang boleh plaintext: link share publik
    https://you-motion.yamzz.tech/prst (memang dibagikan ke pengguna)."""
    hits = []
    for m in URL_RE.finditer(text):
        u = m.group(0).rstrip(").,;]")
        host = _url_host(u)
        if host == "you-motion.yamzz.tech" and u.split(host, 1)[-1].startswith("/prst"):
            continue
        if "$" in host:
            if allow_template: continue
            hits.append(("URL", label, u[:60])); continue
        if any(d in u.lower() for d in URL_DENY) or \
           not any(host == h or host.endswith("." + h) for h in URL_ALLOW):
            hits.append(("URL", label, u[:60]))
    for m in SECRET_RE.finditer(text): hits.append(("SECRET", label, m.group(0)[:24] + "…"))
    return hits

def cmd_source_scan(a):
    hits, files = [], 0
    for base in (AND / "app/src/main", AND / "tools"):
        for f in base.rglob("*"):
            if f.is_file() and f.suffix in (".kt", ".xml", ".py", ".pro", ".kts", ".md") \
               and f.name != "qa_audit.py":
                files += 1; hits += scan_text(f.read_text(errors="ignore"), str(f.relative_to(ROOT)), allow_template=True)
    # katalog plaintext: nama efek katalog tidak boleh muncul sbg string utuh di source main
    _, short = catalog_hashes()
    src = "\n".join(f.read_text(errors="ignore") for f in (AND / "app/src/main").rglob("*.kt"))
    words = set(re.findall(r'"([a-z0-9][a-z0-9\-]{2,40})"', src))
    cat_plain = sorted(w for w in words if H(w) in short)
    print(f"source-scan file={files} url_plaintext={sum(1 for h in hits if h[0]=='URL')} "
          f"secrets_found={sum(1 for h in hits if h[0]=='SECRET')} katalog_plaintext_di_source={len(cat_plain)} "
          f"(=supported set engine, bukan katalog penuh)")
    for h in hits[:20]: print("  HIT", h[0], h[1], h[2])
    ok = not hits
    print("GATE source-scan:", "PASS" if ok else "FAIL")
    return 0 if ok or a.report_only else 1

def strings_of(data, minlen=4):
    out = [m.group(0).decode("ascii", "ignore")
           for m in re.finditer(rb"[\x20-\x7e]{%d,}" % minlen, data)]
    # resources.arsc menyimpan string UTF-16LE: tanpa ini URL/secret di
    # resource lolos dari gate ASCII saja.
    out += [m.group(0).decode("utf-16-le", "ignore")
            for m in re.finditer(rb"(?:[\x20-\x7e]\x00){%d,}" % minlen, data)]
    return out

def cmd_apk_strings(a):
    """Gate release: URL backend plaintext 0, secret 0, katalog plaintext 0.
    Katalog dicek via hash token string di dex/resources/assets."""
    _, short = catalog_hashes(); full, _ = catalog_hashes()
    rc = 0
    for path in a.paths:
        p = Path(path); hits, cat_hits, full_hits, nstr, all_strings = [], set(), set(), 0, []
        with zipfile.ZipFile(p) as z:
            for name in z.namelist():
                if name.startswith("META-INF/") or name.endswith((".png", ".webp", ".jpg")): continue
                data = z.read(name)
                for s in strings_of(data):
                    nstr += 1
                    all_strings.append(s)
                    hits += scan_text(s, name)
                    for tok in re.findall(r"[a-z0-9][a-z0-9\-]{2,60}", s):
                        if H(tok) in short: cat_hits.add(tok)
                    for tok in re.findall(r"[a-z0-9][a-z0-9.\-]{10,80}", s):
                        if H(tok) in full: full_hits.add(tok)
        # token katalog yang memang nama umum / supported engine dikecualikan via allowlist arg
        src_all = "\n".join(f.read_text(errors="ignore") for f in (AND / "app/src/main").rglob("*.kt"))
        implemented = set(re.findall(r'"([a-z0-9][a-z0-9\-]{2,40})"', src_all))
        alias_full = set(re.findall(r'"(com\.[a-z0-9.\-_]+)"', src_all))
        full_hits -= alias_full
        allow = set(a.allow_catalog or []) | supported_effects() | implemented | {"border","color","shadow","transform","stretch","text","image","video","audio","camera","drawing"}
        cat_hits -= allow
        extra = cat_hits - allow
        # token pendek generik dari library (overlay/hue/glow/dll) = false positive;
        # gate keras: full effect-id plaintext 0 + token katalog di luar supported
        # tidak boleh melebihi ambang 60 (katalog penuh plaintext pasti tembus).
        bypass_markers = ("Lewati (Debug)", "Sesi debug lokal", "Login dilewati (Debug)", "DEBUG_LOGIN_BYPASS")
        bypass_hits = sorted({m for m in bypass_markers if any(m in s for s in all_strings)})
        if bypass_hits:
            print(f"  HIT DEBUG-BYPASS di release: {bypass_hits}")
            rc = 1
        print(f"{p.name}: strings={nstr} url/secret_hits={len(hits)} katalog_full_id={len(full_hits)} debug_bypass_hits={len(bypass_hits)} "
              f"katalog_token_di_luar_supported={len(extra)} (ambang 60) {sorted(extra)[:15]}")
        for h in hits[:20]: print("  HIT", h[0], h[1], h[2][:60])
        if hits or full_hits or len(extra) > 60: rc = 1
    print("GATE apk-strings:", "PASS" if rc == 0 else "FAIL")
    return 0 if a.report_only else rc

LOG_SECRET = [
    # Bearer dulu: "Authorization: Bearer <token>" tidak boleh menyisakan token.
    (re.compile(r"(?i)bearer\s+[A-Za-z0-9._~+/=-]{8,}"), "Bearer ***"),
    (re.compile(r"(?i)(token|password|passwd|secret|api[_-]?key|authorization|keystore|store_?password|key_?password)\s*[:=]\s*\S+"), r"\1=***"),
    (re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}"), "[email]"),
    (re.compile(r"ghp_[A-Za-z0-9]{10,}|github_pat_[A-Za-z0-9_]{10,}|sk-[A-Za-z0-9]{10,}"), "***"),
    (re.compile(r"eyJ[A-Za-z0-9_\-]{10,}(\.[A-Za-z0-9_\-]+){1,2}"), "***JWT***"),
]
def sanitize(text):
    for rx, rep in LOG_SECRET: text = rx.sub(rep, text)
    def url_sub(m):
        u = m.group(0)
        host = _url_host(u)
        return u if (any(host == h or host.endswith("." + h) for h in URL_ALLOW)
                     and not any(d in u.lower() for d in URL_DENY)) else "https://***"
    return URL_RE.sub(url_sub, text)

def cmd_sanitize_log(a):
    text = Path(a.paths[0]).read_text(errors="ignore")
    out = sanitize(text)
    Path(a.out).write_text(out)
    print(f"sanitize-log: {len(text)} -> {len(out)} bytes, redactions={text.count('http')-out.count('http')+out.count('***')}")
    return cmd_log_gate(argparse.Namespace(paths=[a.out], report_only=a.report_only))

def cmd_log_gate(a):
    rc = 0
    for path in a.paths:
        text = Path(path).read_text(errors="ignore")
        bad_urls = [m.group(0) for m in URL_RE.finditer(text)
                    if m.group(0) != "https://***"
                    and (any(d in m.group(0).lower() for d in URL_DENY)
                    or not any(_url_host(m.group(0)) == h
                               or _url_host(m.group(0)).endswith("." + h)
                               for h in URL_ALLOW))]
        bad_sec = SECRET_RE.findall(text)
        jwt = re.findall(r"eyJ[A-Za-z0-9_\-]{20,}\.", text)
        print(f"log-gate {Path(path).name}: url_secret={len(bad_urls)} secret={len(bad_sec)} jwt={len(jwt)}")
        if bad_urls or bad_sec or jwt: rc = 1
    print("GATE log:", "PASS" if rc == 0 else "FAIL")
    return 0 if a.report_only else rc

# --- render corpus sandbox: rasterisasi aproksimasi scene (bukan GL device) ---
SIX = ["oscillate", "fade", "spin", "gaussianblur", "rgbsep", "mirror"]
def scene_xml(effect, t_shift=0):
    return (f'<scene title="QA {effect}" width="540" height="960" totalTime="4000" fps="30" bgcolor="#FF0B100C">'
            f'<shape id="1" startTime="0" endTime="4000" fillType="color" s=".rect">'
            f'<transform><location value="270,480"/><scale value="1,1"/>'
            f'<opacity><kf t="0" v="0.4"/><kf t="1" v="1"/></opacity></transform>'
            f'<property name="size" value="200,300"/><fillColor value="#FF2ECC71"/>'
            f'<effect id="com.alightcreative.effects.{effect}"/></shape>'
            f'<text id="2" startTime="0" endTime="4000"><transform><location value="270,140"/>'
            f'<scale value="1,1"/><opacity value="1"/></transform>'
            f'<property name="size" value="220,60"/><content>QA {effect}</content></text></scene>')

def render_frame(xml, ms, w=270, h=480):
    """Raster sederhana: bg + rect layer aktif dgn opacity keyframe. Cukup utk
    gate canvas-tidak-hitam/flicker di sandbox; GL asli digate instrumented."""
    from PIL import Image, ImageDraw
    sc = re.search(r'bgcolor="#([0-9A-Fa-f]{8})"', xml)
    bg = tuple(int(sc.group(1)[i:i+2], 16) for i in (2, 4, 6)) if sc else (0, 0, 0)
    img = Image.new("RGB", (w, h), bg); d = ImageDraw.Draw(img, "RGBA")
    sw = re.search(r'<scene[^>]*width="(\d+)"', xml); sh = re.search(r'<scene[^>]*height="(\d+)"', xml)
    sx = w / float(sw.group(1)) if sw else 0.5; sy = h / float(sh.group(1)) if sh else 0.5
    for lay in re.finditer(r"<(shape|text)\b([^>]*)>(.*?)</\1>", xml, re.S):
        body = lay.group(3)
        loc = re.search(r'<location value="([\d.]+),([\d.]+)"', body)
        size = re.search(r'<property name="size" value="([\d.]+),([\d.]+)"', body)
        if not loc or not size: continue
        kfs = re.findall(r'<kf t="([\d.]+)" v="([\d.]+)"/>', body)
        op = 1.0
        if kfs:
            t = ms / 4000.0; (t0, v0), (t1, v1) = (float(kfs[0][0]), float(kfs[0][1])), (float(kfs[-1][0]), float(kfs[-1][1]))
            op = v0 + (v1 - v0) * max(0.0, min(1.0, (t - t0) / max(t1 - t0, 1e-6)))
        col = re.search(r'<fillColor value="#([0-9A-Fa-f]{8})"', body)
        rgb = tuple(int(col.group(1)[i:i+2], 16) for i in (2, 4, 6)) if col else (120, 200, 140)
        cx, cy = float(loc.group(1)) * sx, float(loc.group(2)) * sy
        hw, hh = min(float(size.group(1)) * sx, w/2), min(float(size.group(2)) * sy, h/2)
        d.rectangle([cx - hw, cy - hh, cx + hw, cy + hh], fill=rgb + (int(255 * op),))
    return img

def frame_stats(img):
    px = list(img.getdata()); n = len(px)
    lum = [sum(p) / 3 for p in px]
    nonblack = sum(1 for l in lum if l > 24) / n
    return nonblack, sum(lum) / n

def cmd_render_corpus(a):
    out = Path(a.out or AND / "tools/qa-out"); out.mkdir(parents=True, exist_ok=True)
    rc = 0
    for eff in SIX:
        frames = [render_frame(scene_xml(eff), ms) for ms in (0, 1000, 2000, 3000)]
        stats = [frame_stats(f) for f in frames]
        diffs = []
        for i in range(1, len(frames)):
            p0, p1 = list(frames[i-1].getdata()), list(frames[i].getdata())
            diffs.append(sum(1 for x, y in zip(p0, p1) if abs(sum(x) - sum(y)) > 30) / len(p0))
        frames[2].save(out / f"qa-{eff}.png")
        black = any(s[0] < 0.02 for s in stats)
        flicker = any(d > 0.60 for d in diffs)   # lompatan >60% piksel = flicker kasar
        print(f"  {eff}: nonblack={[round(s[0],3) for s in stats]} mean_lum={[round(s[1],1) for s in stats]} "
              f"diff={[round(d,3) for d in diffs]} {'HITAM!' if black else ''}{'FLICKER!' if flicker else ''}")
        if black or flicker: rc = 1
    # corpus XML nyata: render frame tengah, cek tidak hitam
    for f in xml_files():
        img = render_frame(f.read_text(errors="ignore"), 1000)
        nb, ml = frame_stats(img)
        print(f"  corpus {f.name}: nonblack={nb:.3f} mean_lum={ml:.1f}")
        if nb < 0.005: print("    PERINGATAN canvas nyaris hitam (aproksimasi sandbox, bukan gate GL)")
    print("GATE render-corpus (sandbox aproksimasi, bukan GL):", "PASS" if rc == 0 else "FAIL")
    return 0 if a.report_only else rc

def cmd_api_smoke(a):
    """Live smoke Finder/ForYou. Base URL HANYA dari env YM_BASE_URL (tidak di repo/log)."""
    import urllib.request
    base = os.environ.get("YM_BASE_URL", "")
    if not base:
        print("api-smoke SKIP: YM_BASE_URL tidak diset (sengaja, URL tidak disimpan di repo)")
        return 0
    rc = 0
    for label, path in (("ping", os.environ.get("YM_PING_PATH", "/api/ping")),
                        ("feed", os.environ.get("YM_FEED_PATH", "/api/feed") + "?q=&page=1&limit=3")):
        try:
            req = urllib.request.Request(base + path, headers={"User-Agent": "okhttp/4.12.0", "Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=20) as r:
                j = json.load(r)
                print(f"  {label}: HTTP {r.status} ok={j.get('ok')} items={len(j.get('items', []))} version={j.get('version')}")
                if r.status != 200: rc = 1
        except Exception as e:
            print(f"  {label}: FAIL {type(e).__name__} {getattr(e, 'code', '')}"); rc = 1
    print("GATE api-smoke:", "PASS" if rc == 0 else "FAIL")
    return 0 if a.report_only else rc

def main():
    p = argparse.ArgumentParser(); p.add_argument("cmd")
    p.add_argument("paths", nargs="*"); p.add_argument("--report-only", action="store_true")
    p.add_argument("--out"); p.add_argument("--allow-catalog", nargs="*")
    a = p.parse_args()
    fn = {"catalog": cmd_catalog, "corpus": cmd_corpus, "source-scan": cmd_source_scan,
          "apk-strings": cmd_apk_strings, "sanitize-log": cmd_sanitize_log,
          "log-gate": cmd_log_gate, "render-corpus": cmd_render_corpus,
          "api-smoke": cmd_api_smoke}
    if a.cmd == "report":
        rc = 0; keep = a.report_only; a.report_only = False
        for c in ("catalog", "corpus", "source-scan", "render-corpus", "api-smoke"):
            print(f"== {c}"); rc |= fn[c](a)
        a.report_only = keep
        print("REPORT keseluruhan:", "PASS" if rc == 0 else "ADA GATE GAGAL (lihat di atas)")
        return 0 if a.report_only else rc
    return fn[a.cmd](a)

if __name__ == "__main__":
    sys.exit(main())
