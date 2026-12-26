from pathlib import Path
from PIL import Image, ImageDraw
from html import escape
import argparse, base64, http.server, json, re, subprocess, tempfile, threading, time, urllib.request, websocket
cli=argparse.ArgumentParser(description='Run the real SugarCube export with offline model and mobile touch emulation.')
cli.add_argument('--format', type=Path, required=True, help='Unmodified official SugarCube 2.37.3 Twine 2 format.js')
cli.add_argument('--model', type=Path, required=True, help='Verified PadPort English-to-Arabic model directory')
cli.add_argument('--classpath', required=True, help='Compiled TwineTranslationProbe, Marian classes, ONNX Runtime desktop and org.json')
cli.add_argument('--java', default='java'); cli.add_argument('--chrome', default='google-chrome')
cli.add_argument('--output', type=Path, required=True)
args=cli.parse_args(); P=args.output.resolve(); P.mkdir(parents=True,exist_ok=True); repo=Path(__file__).resolve().parent.parent
blob=args.format.read_text(); exported=json.loads(blob.removeprefix('window.storyFormat(').rstrip().removesuffix(');'))
assert exported['version']=='2.37.3'; template=exported['source']
label='The Lantern at Dawn'; opening='We should leave before sunrise.'
passages=[('Start', '<img src="images/lantern.png" alt="A lantern at dawn" style="max-width:100%;height:auto"><p>'+opening+'</p><p><<link "Follow the river" "River">><<set $route to "river">><</link>></p><p><<link "Wait for the guard" "Guard">><<set $route to "guard">><</link>></p>'),('River','<p>You found a silver lantern.</p><p>[[Continue to the harbor->Harbor]]</p>'),('Guard','<p>The guard has the key.</p><p>[[Continue to the harbor->Harbor]]</p>'),('Harbor','<p>Save your progress before entering the cave.</p>')]
fixture='<tw-storydata name="The Lantern at Dawn" startnode="1" creator="Twine" creator-version="2.10.0" format="SugarCube" format-version="2.37.3" ifid="0A3747B1-D4DE-483D-9100-DB2E01E06AE1" options="" tags="" zoom="1" hidden><style role="stylesheet" id="twine-user-stylesheet" type="text/twine-css">.passage{font-size:1.15em}.passage img{border-radius:12px}</style><script role="script" id="twine-user-script" type="text/twine-javascript"></script>'
for n,(name,body) in enumerate(passages,1): fixture+=f'<tw-passagedata pid="{n}" name="{name}" tags="" position="0,0" size="100,100">{escape(body)}</tw-passagedata>'
page=template.replace('{{STORY_NAME}}',label).replace('{{STORY_DATA}}',fixture+'</tw-storydata>'); assert page.index('<tw-storydata')<524288
page=page.replace('<head>','<head><script src="/__padport__/bridge.js"></script>',1)
img=Image.new('RGB',(650,275));draw=ImageDraw.Draw(img)
for y in range(275):
 k=y/274;draw.line((0,y,650,y),fill=(int(40+111*k),int(25+47*k),int(85+49*k)))
draw.ellipse((273,65,395,187),fill='#de986e');draw.polygon([(0,275),(0,204),(177,124),(269,185),(457,142),(650,211),(650,275)],fill='#23213e');draw.polygon([(0,275),(0,232),(122,235),(267,201),(472,249),(650,208),(650,275)],fill='#18162e');draw.rounded_rectangle((312,146,348,213),8,fill='#301d38',outline='#ffcf92',width=4);draw.ellipse((322,167,339,196),fill='#ffe6af');img.save(P/'lantern.png')
source=(repo/'app/src/main/java/pl/padport/app/StoryWebClient.java').read_text(); csp=''.join(re.findall(r'"([^\"]*)"',source.split('String CSP=',1)[1].split('final GameSource',1)[0])); assert 'worker-src' in csp
class Handler(http.server.BaseHTTPRequestHandler):
 def log_message(self,*a): pass
 def do_GET(self):
  forms={'/The%20Lantern%20at%20Dawn.html':('text/html',page.encode()),'/__padport__/bridge.js':('application/javascript',(repo/'app/src/main/assets/twine-vn.js').read_bytes()),'/images/lantern.png':('image/png',(P/'lantern.png').read_bytes())}
  if self.path not in forms:self.send_error(404);return
  mime,data=forms[self.path];self.send_response(200);self.send_header('Content-Type',mime);self.send_header('Cache-Control','no-store');self.send_header('Content-Length',str(len(data)))
  if mime=='text/html':self.send_header('Content-Security-Policy',csp)
  self.end_headers();self.wfile.write(data)
servers=[http.server.ThreadingHTTPServer(('127.0.0.1',0),Handler) for _ in range(2)]
for srv in servers:threading.Thread(target=srv.serve_forever,daemon=True).start()
urls=[f'http://127.0.0.1:{s.server_port}/The%20Lantern%20at%20Dawn.html' for s in servers]
process=subprocess.Popen([args.java,'-Dfile.encoding=UTF-8','-cp',args.classpath,'pl.padport.app.TwineTranslationProbe',str(args.model)],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,encoding='utf-8');assert process.stdout.readline().strip()=='READY'
def translate(text):
 process.stdin.write(text+'\n');process.stdin.flush();result=json.loads(process.stdout.readline());assert re.search('[\u0600-\u06ff]',result),(text,result);return result
with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as profile:
 def start(url):
  log=(P/'chrome.log').open('a'); cp=subprocess.Popen([args.chrome,'--headless','--no-sandbox','--disable-dev-shm-usage','--remote-debugging-port=0','--remote-allow-origins=*','--user-data-dir='+profile,url],stdout=log,stderr=log)
  for _ in range(70):
   try:
    port=int((Path(profile)/'DevToolsActivePort').read_text().splitlines()[0]);pages=json.load(urllib.request.urlopen(f'http://localhost:{port}/json/list',timeout=1)); ws=websocket.create_connection(next(p['webSocketDebuggerUrl'] for p in pages if p['type']=='page'),timeout=5);break
   except Exception:time.sleep(.1)
  else:cp.terminate();raise RuntimeError('DevTools did not start')
  counter=0
  def rpc(method,**params):
   nonlocal counter
   counter+=1; ws.send(json.dumps(dict(id=counter,method=method,params=params)))
   while True:
    data=json.loads(ws.recv())
    if data.get('id')==counter:
     assert 'error' not in data,data
     return data['result']
  def ev(js):
   d=rpc('Runtime.evaluate',expression=js,returnByValue=True,awaitPromise=True);assert 'exceptionDetails' not in d,d;return d['result'].get('value')
  def wait(js):
   for i in range(60):
    if ev(js):return
    time.sleep(.08)
   raise AssertionError((js,ev('document.body.innerText.slice(0,1200)')))
  rpc('Emulation.setDeviceMetricsOverride',width=430,height=820,deviceScaleFactor=1,mobile=True)
  rpc('Emulation.setTouchEmulationEnabled',enabled=True,maxTouchPoints=1)
  wait('!!window.SugarCube?.State?.passage && !!document.querySelector(".passage")')
  return cp,ws,rpc,ev,wait
 def stop(cp,ws):
  ws.close();cp.terminate();cp.wait(10);(Path(profile)/'DevToolsActivePort').unlink(missing_ok=True)
 cp,ws,rpc,ev,wait=start(urls[0]);
 try:
  assert ev('SugarCube.State.passage')=='Start';wait('document.querySelector(".passage img").naturalWidth===650');print('Authentic SugarCube 2.37.3 startup, selected HTML filename with spaces, and local game image pass')
  assert ev(f'fetch({json.dumps(urls[1])}).then(()=>false,()=>true)');print('Published browser page is prevented from fetching another origin under the same app CSP')
  ev('PadPortTwine.enable(true)')
  outputs={}
  for _ in range(3):
   job=ev('PadPortTwine.take()')
   for _ in range(40):
    if job:break
    time.sleep(.06);job=ev('PadPortTwine.take()')
   assert job, 'No passage text reached the translation queue'
   value=translate(job['text']);outputs[job['text']]=value
   ev('PadPortTwine.result('+str(job['id'])+','+json.dumps(value)+')')
  assert opening in outputs and 'Follow the river' in outputs and 'Wait for the guard' in outputs,outputs
  assert ev('document.querySelector(".passage p").textContent')==outputs[opening]
  assert ev('document.querySelector("a[data-passage=River]").textContent')==outputs['Follow the river']
  (P/'RPG-Player-Twine-Arabic-Browser.png').write_bytes(base64.b64decode(rpc('Page.captureScreenshot',format='png',fromSurface=True)['data']))
  print('Actual offline Marian ONNX output applied to rendered dialogue and the original two branch links:',json.dumps(outputs,ensure_ascii=False))
  ev('PadPortTwine.enable(false)'); assert ev('document.querySelector(".passage p").textContent')==opening
  assert ev('document.querySelector("a[data-passage=River]").textContent')=='Follow the river'
  assert ev('PadPortTwine.control("next")') is False and ev('SugarCube.State.passage')=='Start'
  ev('PadPortTwine.enable(true)'); time.sleep(.11)
  for _ in range(3):
   job=ev('PadPortTwine.take()');assert job,job
   ev('PadPortTwine.result('+str(job['id'])+','+json.dumps(outputs[job['text']])+')')
  # Touch a translated original link without re-implementing engine navigation.
  x,y=ev('(()=>{const r=document.querySelector("a[data-passage=River]").getBoundingClientRect();return [r.x+r.width/2,r.y+r.height/2]})()');rpc('Input.dispatchTouchEvent',type='touchStart',touchPoints=[dict(x=x,y=y)]);rpc('Input.dispatchTouchEvent',type='touchEnd',touchPoints=[])
  wait('SugarCube.State.passage==="River" && SugarCube.State.variables.route==="river"');
  job=ev('PadPortTwine.take()');assert job
  assert ev('PadPortTwine.control("previous")');wait('SugarCube.State.passage==="Start"');ev('PadPortTwine.result('+str(job['id'])+',"لا يجب أن تظهر")');assert 'لا يجب أن تظهر' not in ev('document.querySelector(".passage").textContent');
  assert ev('PadPortTwine.control("next")');wait('SugarCube.State.passage==="River"');
  ev('PadPortTwine.enable(false)');assert 'You found a silver lantern.' in ev('document.querySelector(".passage").textContent');
  assert ev('PadPortTwine.control("saves")');wait('document.querySelector("#ui-dialog").classList.contains("open")');
  assert ev('SugarCube.Save.browser.slot.save(0,"River checkpoint")===undefined || SugarCube.Save.browser.slot.has(0)');print('Real finger event, branching state, history, native Saves target, original toggle, and stale translation rejection pass')
 finally:stop(cp,ws)
 cp,ws,rpc,ev,wait=start(urls[0]);
 try:
  assert ev('SugarCube.Save.browser.slot.has(0)');ev('SugarCube.Save.browser.slot.load(0).then(()=>SugarCube.Engine.show())');wait('SugarCube.State.passage==="River" && SugarCube.State.variables.route==="river"');
  wait('!!document.querySelector("#passage-river:not(.passage-in)")');assert ev('PadPortTwine.control("next")'),ev('document.querySelector("#passage-river").outerHTML');wait('SugarCube.State.passage==="Harbor"');
  rpc('Page.navigate',url=urls[1]);wait('window.SugarCube?.State?.passage==="Start"');assert ev('SugarCube.Save.browser.slot.has(0)===false');
  print('Save/restore across browser restart and separate-origin duplicate import isolation pass')
 finally:stop(cp,ws)
process.stdin.close();process.wait(timeout=8)
