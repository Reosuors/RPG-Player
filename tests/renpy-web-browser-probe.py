import argparse, base64, functools, re, http.server, json, pathlib, subprocess, tempfile, threading, time, urllib.request, websocket
cli=argparse.ArgumentParser(description='Replay the official Ren’Py 8.6.2 The Question web export in a mobile-sized browser.')
cli.add_argument('--export', type=pathlib.Path, required=True, help='Extracted Web export of the official The Question SDK demo')
cli.add_argument('--model', type=pathlib.Path, required=True, help='Verified PadPort English-to-Arabic model directory')
cli.add_argument('--classpath', required=True, help='Compiled TwineTranslationProbe, Marian classes, ONNX Runtime desktop and org.json')
cli.add_argument('--java', default='java'); cli.add_argument('--chrome', default='google-chrome')
cli.add_argument('--output', type=pathlib.Path, required=True)
args=cli.parse_args();P=args.output.resolve();P.mkdir(parents=True,exist_ok=True)
R=pathlib.Path(__file__).resolve().parent.parent;B=R/'app/src/main'
source=(B/'java/pl/padport/app/StoryWebClient.java').read_text();CSP=''.join(re.findall(r'"([^\"]*)"',source.split('String CSP=',1)[1].split('final GameSource',1)[0]));assert 'worker-src' in CSP
h=(args.export/'index.html').read_text().replace('<head>','<head><script src="/__padport__/bridge.js"></script>',1).encode()
class Serve(http.server.SimpleHTTPRequestHandler):
 def log_message(self,*a): pass
 def do_GET(self):
  if self.path.split('?')[0] in ('/','/index.html','/__padport__/bridge.js'):
   index=self.path.split('?')[0] != '/__padport__/bridge.js';data=h if index else (B/'assets/renpy-web-vn.js').read_bytes();self.send_response(200);self.send_header('Content-Type','text/html' if index else 'application/javascript');self.send_header('Content-Length',str(len(data)));self.send_header('X-Content-Type-Options','nosniff');
   if index:self.send_header('Content-Security-Policy',CSP)
   self.end_headers();self.wfile.write(data);return
  super().do_GET()
server=http.server.ThreadingHTTPServer(('127.0.0.1',0),functools.partial(Serve,directory=args.export))
threading.Thread(target=server.serve_forever,daemon=True).start()
with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as prof, (P/'chrome.log').open('w') as log:
 chrome=subprocess.Popen([args.chrome,'--headless','--no-sandbox','--disable-dev-shm-usage','--enable-webgl','--use-angle=swiftshader','--enable-unsafe-swiftshader','--remote-debugging-port=0','--remote-allow-origins=*','--user-data-dir='+prof,f'http://127.0.0.1:{server.server_port}/'],stdout=log,stderr=log)
 try:
  for _ in range(70):
   try:
    port=int((pathlib.Path(prof)/'DevToolsActivePort').read_text().splitlines()[0]);t=json.load(urllib.request.urlopen(f'http://localhost:{port}/json/list',timeout=1))[0];ws=websocket.create_connection(t['webSocketDebuggerUrl'],timeout=5);break
   except Exception:time.sleep(.1)
  else:raise RuntimeError('Browser did not start')
  seq=0
  def rpc(method,**params):
   global seq
   seq+=1;ws.send(json.dumps(dict(id=seq,method=method,params=params)))
   while True:
    d=json.loads(ws.recv());
    if d.get('id')==seq:
     assert 'error' not in d,d;return d['result']
  def ev(expression):
   d=rpc('Runtime.evaluate',expression=expression,returnByValue=True,awaitPromise=True);assert 'exceptionDetails' not in d,d;return d['result'].get('value')
  def pic(filename):
   (P/filename).write_bytes(base64.b64decode(rpc('Page.captureScreenshot',format='png',fromSurface=True)['data']))
  def touch(x,y):
   rpc('Input.dispatchTouchEvent',type='touchStart',touchPoints=[dict(x=x,y=y)]);rpc('Input.dispatchTouchEvent',type='touchEnd',touchPoints=[]);time.sleep(.23)
  rpc('Runtime.enable');rpc('Emulation.setDeviceMetricsOverride',width=1100,height=525,deviceScaleFactor=1,mobile=True);rpc('Emulation.setTouchEmulationEnabled',enabled=True,maxTouchPoints=1)
  for _ in range(100):
   if ev('!!document.querySelector("#canvas") && (!document.querySelector("#presplash")||getComputedStyle(document.querySelector("#presplash")).display==="none")'):break
   time.sleep(.15)
  time.sleep(.8)
  assert ev('typeof renpy_exec=== "function" && typeof PadPortRenPy==="object"');pic('RenPy-Official-Demo-Boot.png')
  def py(code):return ev('Promise.race([renpy_exec('+json.dumps(code)+'),new Promise((_,r)=>setTimeout(()=>r(Error("RenPy timeout")),4000))])')
  def scene():return py("from renpy import exports as e; result = dict(type=str(e.current_interact_type()), say=e.get_screen('say').scope.get('what') if e.get_screen('say') else None, choices=[i.caption for i in e.get_screen('choice').scope.get('items', [])] if e.get_screen('choice') else [])")
  def wait(fn):
   for _ in range(60):
    value=fn()
    if value:return value
    time.sleep(.1)
   raise AssertionError('Wait condition did not arrive')
  touch(142,201);wait(lambda:scene()['type']=='say');origin=scene();print('Started real official demo, first dialogue:',origin['say'])
  trans=subprocess.Popen([args.java,'-Dfile.encoding=UTF-8','-cp',args.classpath,'pl.padport.app.TwineTranslationProbe',str(args.model)],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,encoding='utf-8');assert trans.stdout.readline().strip()=='READY'
  def translate_pending():
   job=wait(lambda:ev('PadPortRenPy.take()'));trans.stdin.write(job['text']+'\n');trans.stdin.flush();out=json.loads(trans.stdout.readline());assert re.search('[\u0600-\u06ff]',out),(job,out)
   ev('PadPortRenPy.result('+str(job['id'])+','+json.dumps(out)+')');return out
  ev('PadPortRenPy.enable(true)');out=translate_pending();assert ev('document.querySelector("#padport-renpy-arabic").textContent')==out
  print('Offline model rendered Arabic in the original dialogue bounds without changing the game');pic('RenPy-Arabic-Over-Dialogue.png')
  ev('PadPortRenPy.enable(false)');assert ev('document.querySelector("#padport-renpy-arabic").hidden')
  ev('PadPortRenPy.enable(true)');old=wait(lambda:ev('PadPortRenPy.take()'))
  assert ev('PadPortRenPy.control("next")');wait(lambda:scene()['say']!=origin['say'])
  ev('PadPortRenPy.result('+str(old['id'])+','+json.dumps(out)+')');assert ev('document.querySelector("#padport-renpy-arabic").hidden')
  ev('PadPortRenPy.enable(false)');print('Original and late-reply rejection leave the next frame untouched')
  assert ev('PadPortRenPy.control("previous")');wait(lambda:scene()['say']==origin['say']);print('Reader Next and Back follow real RenPy dialogue')
  for n in range(16):
   data=scene();
   if data['choices']:break
   touch(741,410);time.sleep(.15)
  assert len(data['choices'])==2,data
  assert ev('PadPortRenPy.control("next")');time.sleep(.4);assert scene()['choices']==data['choices'], 'Next must not select a story branch'
  ev('PadPortRenPy.enable(true)');[translate_pending() for _ in range(3)];assert ev('document.querySelector("#padport-renpy-arabic").childElementCount')==3
  assert ev('[...document.querySelectorAll(".padport-renpy-translation[data-kind=choice]")].every((r,i)=>{const b=r.getBoundingClientRect();return b.left<548&&b.right>548&&b.top<[175,217][i]&&b.bottom>[175,217][i]})')
  pic('RenPy-Arabic-Over-Choices.png');print('Arabic occupies the rendered bounds of both original choice captions, without moving the controls')
  assert ev('document.elementFromPoint(548,176).id === "canvas"');touch(548,176);wait(lambda:scene()['type']=='say' and scene()['say'] and not scene()['choices']);branch=scene();assert branch['say']!=data['say'] and not branch['choices'];print('Physical touch selected a real RenPy game branch:',branch['say'])
  assert ev('PadPortRenPy.control("saves")');wait(lambda:py("from renpy import exports as e; result = bool(e.get_screen('save') or e.get_screen('load'))"));print('Reader menu command opened the real Save/Load screen'); assert ev('document.querySelector("#padport-renpy-arabic").hidden')
  pic('RenPy-Real-Save-Screen.png'); print('Save screen rendered')
  touch(377,176);time.sleep(.5);pic('RenPy-Real-Saved-Screen.png');assert py("from renpy import exports as e; result = e.can_load('1-1')")
  time.sleep(1.5);rpc('Page.reload',ignoreCache=True)
  wait(lambda:ev('typeof renpy_exec==="function"&&!!document.getElementById("canvas")&&!document.getElementById("presplash")'))
  time.sleep(.6);pic('RenPy-Real-After-Reload.png');assert py("from renpy import exports as e; result = e.can_load('1-1')")
  touch(140,233);pic('RenPy-Real-Load-Screen.png');touch(377,176);time.sleep(.5);pic('RenPy-Real-After-Load.png');restored=scene();assert restored['say']==branch['say'],(restored,branch);print('Actual IDBFS save survived a page restart and restored the exact chosen branch')
  trans.stdin.close();trans.wait(timeout=6)
 finally:
  if 'trans' in globals() and trans.poll() is None:trans.terminate();trans.wait(timeout=6)
  chrome.terminate();chrome.wait(timeout=12)
