// الصق هذا الكود في Cloudflare Worker الخاص بموقعك (hidaia-license.hidaia.workers.dev)
// استبدل APPS_SCRIPT_URL برابط Google Apps Script الذي ينتهي بـ /exec
const APPS_SCRIPT_URL = "https://script.google.com/macros/s/YOUR_SCRIPT_ID/exec";

export default {
  async fetch(request) {
    const url = new URL(request.url);
    const deviceId = url.searchParams.get("device_id");
    const action = url.searchParams.get("action");

    // 1) طلب التحقق من تطبيق HIDPLAYER PRO
    if (action === "check" && deviceId) {
      const target = `${APPS_SCRIPT_URL}?action=check&device_id=${encodeURIComponent(deviceId)}`;
      const res = await fetch(target, { redirect: "follow" });
      const text = await res.text();
      return new Response(text, {
        headers: {
          "Content-Type": "application/json; charset=utf-8",
          "Access-Control-Allow-Origin": "*"
        }
      });
    }

    // 2) صفحة ويب أنيقة عند فتح الرابط من المتصفح
    return new Response(`<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="UTF-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>HIDPLAYER PRO Portal</title>
<style>
  body{margin:0;background:#060B18;color:#fff;font-family:system-ui;display:flex;align-items:center;justify-content:center;min-height:100vh}
  .card{background:#0E172C;border:2px solid #00E5FF;border-radius:18px;padding:32px;max-width:440px;width:90%;text-align:center}
  h1{color:#00E5FF;margin:0 0 10px}
  input,button{width:100%;padding:12px;margin:8px 0;border-radius:10px;border:1px solid #334155;background:#060B18;color:#fff;font-size:15px;box-sizing:border-box}
  button{background:#00E5FF;color:#000;font-weight:900;border:none;cursor:pointer}
  pre{background:#03050B;padding:12px;border-radius:10px;text-align:left;direction:ltr;overflow:auto;font-size:13px;color:#4ADE80}
</style>
</head>
<body>
  <div class="card">
    <h1>HIDPLAYER PRO V3</h1>
    <p>فحص حالة تفعيل جهاز TV Box</p>
    <input id="dev" placeholder="أدخل رقم الجهاز مثل LP-A1B2C3">
    <button onclick="check()">فحص التفعيل</button>
    <pre id="out">بانتظار الإدخال...</pre>
  </div>
  <script>
    async function check(){
      const id = document.getElementById('dev').value.trim();
      if(!id) return;
      document.getElementById('out').textContent = 'جاري الفحص...';
      const r = await fetch('?action=check&device_id=' + encodeURIComponent(id));
      document.getElementById('out').textContent = await r.text();
    }
  </script>
</body>
</html>`, { headers: { "Content-Type": "text/html; charset=utf-8" } });
  }
};
