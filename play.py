import json,urllib.request,os,subprocess,time,uuid,concurrent.futures as cf,sys
g=lambda u:urllib.request.urlopen(u).read()
v=next(x for x in json.loads(g("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))["versions"] if x["id"]=="26.3")
m=json.loads(g(v["url"]))
for d in("lib","g/resourcepacks","s","assets/indexes","assets/objects"): os.makedirs(d,exist_ok=True)
open("lib/c.jar","wb").write(g(m["downloads"]["client"]["url"]));open("s/server.jar","wb").write(g(m["downloads"]["server"]["url"]))
def ok(l): return all(r["action"]=="allow" if r.get("os",{}).get("name") in(None,"linux") else r["action"]!="allow" for r in l.get("rules",[])) 
def lib(t):
    i,l=t;a=l.get("downloads",{}).get("artifact")
    if a and ok(l): open(f"lib/{i}.jar","wb").write(g(a["url"]))
idx=m["assetIndex"];raw=g(idx["url"]);open(f"assets/indexes/{idx['id']}.json","wb").write(raw)
def obj(h):
    os.makedirs("assets/objects/"+h[:2],exist_ok=True);open(f"assets/objects/{h[:2]}/{h}","wb").write(g(f"https://resources.download.minecraft.net/{h[:2]}/{h}"))
objs={o["hash"] for n,o in json.loads(raw)["objects"].items() if not n.endswith(".ogg")}
with cf.ThreadPoolExecutor(24) as ex: list(ex.map(lib,enumerate(m["libraries"])));list(ex.map(obj,objs))
open("s/eula.txt","w").write("eula=true\n");open("s/server.properties","w").write("online-mode=false\nlevel-type=minecraft\\:flat\nview-distance=3\nspawn-protection=0\nwhite-list=false\nenforce-whitelist=false\n")
srv=subprocess.Popen(["java","-Xmx1500m","-jar","server.jar","nogui"],cwd="s",stdin=subprocess.PIPE,stdout=open("server.log","w"),text=True)
for _ in range(90):
    if "Done (" in open("server.log").read(): break
    time.sleep(2)
say=lambda c:(srv.stdin.write(c+"\n"),srv.stdin.flush())
for c in('scoreboard objectives add s dummy {text:"NANO GAMES",color:"gold"}',"scoreboard objectives setdisplay sidebar s",*[f"scoreboard players set Line_number_{i} s {i}" for i in range(6)],"scoreboard objectives setdisplay list s","time set day"): say(c)
open("g/resourcepacks/p.zip","wb").write(open("p.zip","rb").read())
import zipfile
wv=json.loads(zipfile.ZipFile("lib/c.jar").read("version.json"))["world_version"]
open("g/options.txt","w").write(f"version:{wv}\n"+'onboardAccessibility:false\nskipMultiplayerWarning:true\njoinedFirstServer:true\ntutorialStep:none\nguiScale:2\nrenderDistance:3\npauseOnLostFocus:false\nresourcePacks:["vanilla","file/p.zip"]\nincompatibleResourcePacks:["file/p.zip"]\nsoundCategory_master:0.0\n')
cp=":".join(os.path.abspath("lib/"+f) for f in os.listdir("lib"))
jvm=[]
for x in m["arguments"]["jvm"]:
    if isinstance(x,str) and x not in("-cp","${classpath}"): jvm.append(x.replace("${natives_directory}",os.path.abspath("nat")).replace("${launcher_name}","t").replace("${launcher_version}","1").replace("${classpath}",cp))
os.makedirs("nat",exist_ok=True)
cl=subprocess.Popen(["java","-Xmx2500m",*jvm,"-cp",cp,m["mainClass"],"--username","Tester","--version","26.3","--gameDir","g","--assetsDir","assets","--assetIndex",idx["id"],"--uuid",uuid.uuid4().hex,"--accessToken","0","--width","1280","--height","720","--quickPlayMultiplayer","localhost:25565"],stdout=open("client.log","w"),stderr=subprocess.STDOUT)
for i in range(60):
    time.sleep(4)
    if "joined the game" in open("server.log").read(): break
    if cl.poll() is not None: break
time.sleep(25);say("gamemode spectator @a");say("time set noon")
shot=lambda n:subprocess.run(f"import -window root {n}.png",shell=True)
shot("one");subprocess.run("xdotool keydown Tab",shell=True);time.sleep(2);shot("two");subprocess.run("xdotool keyup Tab",shell=True)
cl.kill();say("stop")
