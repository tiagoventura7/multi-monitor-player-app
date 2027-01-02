"""Imita o mínimo da interface web do player, para os testes no emulador. Uso: player_falso.py porta [password] [antigo]
Recente: "/" (Basic Settings) sem password, "/advanced" com ela. Antigo: uma só página, com chave para tudo."""
import json, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs
PORT, KEY = int(sys.argv[1]), (sys.argv[2] if len(sys.argv) > 2 else "")
OLD = "antigo" in sys.argv
BASIC = """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Multi-Monitor Player · Basic Settings</title><style>body{margin:0;padding:16px;background:#121418;color:#e8eaee;font:16px sans-serif}button{font:inherit;padding:12px;margin:6px 0;display:block}#mask{display:none}#mask.on{display:block}</style></head>
<body><h1>Basic Settings</h1><p id="st">...</p><button onclick="fin.click()">Inserir ficheiros</button><input type="file" id="fin" multiple accept="video/*,image/*,audio/*" hidden>
<button id="b_adv" onclick="mask.className='on'">Abrir avancadas</button><div id="mask"><form id="dlg"><h2>Password das avancadas</h2><input type="password" id="pw"><button type="button" id="b_cancel" onclick="mask.className=''">Cancelar</button><button>Entrar</button></form></div>
<script>dlg.onsubmit=async e=>{e.preventDefault();const r=await fetch("/basic/login",{method:"POST",body:JSON.stringify({pw:pw.value})});if(r.ok){sessionStorage.mmp_key=pw.value;location.href="/advanced"}};
setInterval(async()=>{try{const r=await fetch("/basic/state");st.textContent=r.ok?"ligado":"recusado"}catch(e){st.textContent="desligado"}},500)</script></body></html>"""
PAGE = """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Multi-Monitor Player</title><style>body{margin:0;padding:16px;background:#121418;color:#e8eaee;font:16px sans-serif}button{font:inherit;padding:12px;margin:6px 0;display:block}#sheet{display:none}#sheet.on{display:block}</style></head>
<body><h1>Player de teste</h1><p id="st">...</p><button onclick="document.querySelector('#files').click()">Enviar ficheiros</button><input type="file" id="files" multiple style="display:none" accept="video/*,audio/*,image/*,.pptx">
<button onclick="document.querySelector('#sheet').className='on'">Abrir menu</button><div id="sheet"><button id="sh_x" onclick="this.parentNode.className=''">Menu aberto</button></div>
<p id="up"></p><a href="/dmx">DMX</a><script>const K=new URLSearchParams(location.search).get("key")||sessionStorage.mmp_key||"";
document.querySelector("#files").onchange=async e=>{for(const f of e.target.files){const r=await fetch("/web/upload?key="+K+"&name="+encodeURIComponent(f.name),{method:"POST",body:f});up.textContent="enviado "+(await r.json()).n}};
setInterval(async()=>{try{const r=await fetch("/api/state?key="+K);st.textContent=r.ok?"ligado":"sem chave"}catch(e){st.textContent="desligado"}},500)</script></body></html>"""
class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def out(self, code, body, t="application/json"):
        b = body.encode() if isinstance(body, str) else json.dumps(body).encode()
        self.send_response(code); self.send_header("Content-Type", t + "; charset=utf-8"); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        u = urlparse(self.path); q = parse_qs(u.query)
        if u.path == "/": return self.out(200, PAGE if OLD else BASIC, "text/html")
        if u.path == "/advanced" and not OLD: return self.out(200, PAGE, "text/html")
        if u.path == "/basic/state" and not OLD: return self.out(200, {"items": [], "outs": [{}, {}], "sig": ""})
        if u.path == "/dmx": return self.out(200, "<title>MMP · DMX</title><body><h1>Janela DMX</h1>", "text/html")
        if u.path == "/favicon.ico": return self.out(204, "")
        if KEY and q.get("key", [""])[0] != KEY and self.headers.get("X-Api-Key") != KEY: return self.out(403, {"ok": False, "error": "key"})
        if u.path == "/api/state": return self.out(200, {"app": "Multi-Monitor Player", "release": "Beta V0.121", "outputs": [{}, {}]})
        if u.path == "/web/api/state": return self.out(200, {"urls": [f"http://mmp.local:{PORT}/", f"http://192.168.77.5:{PORT}/"]})
        self.out(404, {"ok": False})
    def do_POST(self):
        b = self.rfile.read(int(self.headers["Content-Length"]))
        if self.path == "/basic/login": return self.out(200 if json.loads(b).get("pw") == KEY else 403, {})
        self.out(200, {"n": len(b)})
ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
