// Generated from core/src/main/resources/share-code.html: the short address's code page. Keep it byte-identical,
// trailing newline included (ShareCodeTests compares it with the file). To regenerate, paste the whole file
// between the delimiters below and keep the blank line before the closing `"""#`.
// {{MESSAGE}} and {{MESSAGE_CLASS}} are filled in by HttpShareServer (fixed English text only, never input).
enum ShareCodeHtml {
    static let page = #"""
<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="referrer" content="no-referrer">
<meta name="theme-color" content="#06080C">
<title>CrossDrop: enter the code</title>
<style>
  :root { color-scheme: dark; }
  * { box-sizing: border-box; margin: 0; }
  body {
    min-height: 100vh; padding: 28px 18px 44px;
    font: 15px/1.5 -apple-system, "Segoe UI", Roboto, sans-serif;
    color: #F4F7F9;
    background:
      radial-gradient(70% 40% at 50% -6%, rgba(92,242,192,.13), transparent 70%),
      radial-gradient(60% 30% at 50% 108%, rgba(92,242,192,.07), transparent 70%),
      #06080C;
  }
  .wrap { max-width: 420px; margin: 0 auto; }
  .brand { display: flex; align-items: center; gap: 10px; }
  .mark {
    width: 26px; height: 26px; border-radius: 50%; flex: none; position: relative;
    border: 3px solid #5CF2C0; box-shadow: 0 0 14px rgba(92,242,192,.45);
  }
  .mark::after { content: ""; position: absolute; inset: 5px; border-radius: 50%; background: #5CF2C0; }
  .name { font-size: 22px; font-weight: 700; letter-spacing: -.2px; }
  .card {
    margin-top: 28px; padding: 22px 20px;
    background: rgba(255,255,255,.045); border: 1px solid rgba(255,255,255,.09); border-radius: 18px;
  }
  h1 { font-size: 19px; font-weight: 650; }
  p { color: #9AA6B2; font-size: 14px; margin-top: 6px; }
  label { display: block; margin-top: 18px; font-size: 13px; color: #9AA6B2; }
  input {
    display: block; width: 100%; margin-top: 6px; padding: 14px 16px;
    font: 600 26px/1.2 ui-monospace, "SF Mono", Menlo, Consolas, monospace; letter-spacing: 6px; text-align: center;
    color: #F4F7F9; background: rgba(0,0,0,.35);
    border: 1px solid rgba(255,255,255,.14); border-radius: 14px; outline: none;
  }
  input:focus { border-color: #5CF2C0; box-shadow: 0 0 0 3px rgba(92,242,192,.18); }
  button {
    display: block; width: 100%; margin-top: 14px; padding: 14px 16px;
    font: 600 16px/1.2 -apple-system, "Segoe UI", Roboto, sans-serif;
    color: #06080C; background: #5CF2C0; border: 0; border-radius: 999px; cursor: pointer;
    box-shadow: 0 0 22px rgba(92,242,192,.35);
  }
  .msg { display: none; }
  .msg.on {
    display: block; margin-top: 16px; padding: 10px 14px; font-size: 14px; color: #FFC46B;
    background: rgba(255,196,107,.08); border: 1px solid rgba(255,196,107,.3); border-radius: 12px;
  }
  .foot { margin-top: 18px; color: #6B7682; font-size: 12px; text-align: center; }
</style>
</head>
<body>
<div class="wrap">
  <div class="brand"><span class="mark" aria-hidden="true"></span><span class="name">CrossDrop</span></div>
  <form class="card" method="get" action="/" autocomplete="off">
    <h1>Enter the code</h1>
    <p>It is on the screen of the device that's sharing, under the QR code.</p>
    <label for="code">6-digit code</label>
    <input id="code" name="code" inputmode="numeric" autocomplete="one-time-code" maxlength="7"
           pattern="[0-9 ]*" placeholder="000 000" required autofocus>
    <div class="{{MESSAGE_CLASS}}" role="alert">{{MESSAGE}}</div>
    <button type="submit">Open the files</button>
  </form>
  <div class="foot">Files go straight from that device over this network. Nothing is uploaded.</div>
</div>
</body>
</html>

"""#
}
