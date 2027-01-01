import json,urllib.request,os,subprocess,time,uuid,concurrent.futures as cf,sys
g=lambda u:urllib.request.urlopen(u).read()
v=next(x for x in json.loads(g("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))["versions"] if x["id"]=="26.3")
m=json.loads(g(v["url"]))
for d in("lib","g/resourcepacks","s","assets/indexes","assets/objects"): os.makedirs(d,exist_ok=True)
open("lib/c.jar","wb").write(g(m["downloads"]["client"]["url"]));None
def ok(l): return all(r["action"]=="allow" if r.get("os",{}).get("name") in(None,"linux") else r["action"]!="allow" for r in l.get("rules",[])) 
def lib(t):
    i,l=t;a=l.get("downloads",{}).get("artifact")
    if a and ok(l): open(f"lib/{i}.jar","wb").write(g(a["url"]))
idx=m["assetIndex"];raw=g(idx["url"]);open(f"assets/indexes/{idx['id']}.json","wb").write(raw)
def obj(h):
    os.makedirs("assets/objects/"+h[:2],exist_ok=True);open(f"assets/objects/{h[:2]}/{h}","wb").write(g(f"https://resources.download.minecraft.net/{h[:2]}/{h}"))
objs={o["hash"] for n,o in json.loads(raw)["objects"].items() if not n.endswith(".ogg")}
with cf.ThreadPoolExecutor(24) as ex: list(ex.map(lib,enumerate(m["libraries"])));list(ex.map(obj,objs))
UA={"User-Agent":"phuwmc/PHUWMC pack check"}
def get(u,**h): return urllib.request.urlopen(urllib.request.Request(u,headers={**UA,**h})).read()
b=json.loads(get("https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest"));open("s/server.jar","wb").write(get(b["downloads"]["server:default"]["url"]))
os.makedirs("s/plugins",exist_ok=True)
rel=json.loads(get("https://api.github.com/repos/phuwmc/PHUWMC/releases/tags/v3.103.0"))
open("s/plugins/phuwmc.jar","wb").write(get(next(x for x in rel["assets"] if x["name"].startswith("phuwmc-core"))["browser_download_url"]))
open("s/eula.txt","w").write("eula=true\n");open("s/server.properties","w").write("online-mode=false\nlevel-type=minecraft\\:flat\nview-distance=3\nspawn-protection=0\nwhite-list=false\nenforce-whitelist=false\n")
subprocess.run(["java","-Dpaperclip.patchonly=true","-jar","server.jar"],cwd="s",stdout=subprocess.DEVNULL)
import glob
os.makedirs("hold/out",exist_ok=True);print(subprocess.run(["javac","-nowarn","-cp",":".join(glob.glob("s/libraries/**/*.jar",recursive=True)),"-d","hold/out","hold/src/Hold.java"],capture_output=True,text=True).stderr[-1500:])
subprocess.run("cp hold/plugin.yml hold/out/ && jar cf s/plugins/hold.jar -C hold/out .",shell=True)
srv=subprocess.Popen(["java","-Xmx1500m","-jar","server.jar","nogui"],cwd="s",stdin=subprocess.PIPE,stdout=open("server.log","w"),text=True)
for _ in range(90):
    if "Done (" in open("server.log").read(): break
    time.sleep(2)
say=lambda c:(srv.stdin.write(c+"\n"),srv.stdin.flush())
say("time set day")
open("g/resourcepacks/p.zip","wb").write(open("p.zip","rb").read())
import zipfile
wv=json.loads(zipfile.ZipFile("lib/c.jar").read("version.json"))["world_version"]
open("g/options.txt","w").write(f"version:{wv}\n"+'onboardAccessibility:false\nskipMultiplayerWarning:true\njoinedFirstServer:true\ntutorialStep:none\nguiScale:2\nrenderDistance:3\npauseOnLostFocus:false\nresourcePacks:["vanilla","file/p.zip"]\nincompatibleResourcePacks:[]\nsoundCategory_master:0.0\n')

A={"User-Agent":"phuwmc/PHUWMC pack check"}
def j(u): return json.loads(urllib.request.urlopen(urllib.request.Request(u,headers=A)).read())
def dl(u,p): open(p,"wb").write(urllib.request.urlopen(urllib.request.Request(u,headers=A)).read())
load=j("https://meta.fabricmc.net/v2/versions/loader/26.3")[0]["loader"]["version"]
prof=j(f"https://meta.fabricmc.net/v2/versions/loader/26.3/{load}/profile/json")
os.makedirs("fab",exist_ok=True)
for k,l in enumerate(prof["libraries"]):
    g_,a_,v_=l["name"].split(":")[:3];dl(l["url"]+f"{g_.replace('.','/')}/{a_}/{v_}/{a_}-{v_}.jar",f"fab/{k}.jar")
os.makedirs("mods",exist_ok=True);got={}
import urllib.parse as up
def mod(slug):
    if slug in got: return got[slug]
    q=up.urlencode({"loaders":'["fabric"]',"game_versions":'["26.3"]'})
    try: vs=j(f"https://api.modrinth.com/v2/project/{slug}/version?{q}")
    except Exception as e: vs=[]
    if not vs: got[slug]=None; return None
    v=vs[0];f=next((x for x in v["files"] if x["primary"]),v["files"][0]);p=f"mods/{slug}.jar";dl(f["url"],p);out=[p]
    got[slug]=out
    for d in v["dependencies"]:
        if d["dependency_type"]=="required" and d.get("project_id"): out+= [x for x in (mod(d["project_id"]) or []) if x not in out]
    print("MOD",slug,v["version_number"],flush=True); return out
import shutil
from subprocess import run
fix=[x for x in m["arguments"]["jvm"] if isinstance(x,str) and x not in("-cp","${classpath}")]
def play(name,mods,fabric=True):
    shutil.rmtree("g/mods",ignore_errors=True);os.makedirs("g/mods")
    for p in mods: shutil.copy(p,"g/mods")
    jars=[os.path.abspath("lib/"+f) for f in os.listdir("lib")];
    if fabric: jars=[os.path.abspath("fab/"+f) for f in os.listdir("fab")]+jars
    cp=":".join(jars);jvm=[x.replace("${natives_directory}",os.path.abspath("nat")).replace("${launcher_name}","t").replace("${launcher_version}","1") for x in fix]
    if fabric: jvm.append("-Dfabric.gameJarPath="+os.path.abspath("lib/c.jar"))
    n0=open("server.log").read().count("logged in with entity id")
    cl=subprocess.Popen(["java","-Xmx2500m",*jvm,"-cp",cp,prof["mainClass"] if fabric else m["mainClass"],"--username","Tester","--version","26.3","--gameDir","g","--assetsDir","assets","--assetIndex",idx["id"],"--uuid",uuid.uuid4().hex,"--accessToken","0","--width","1280","--height","720","--quickPlayMultiplayer","localhost:25565"],stdout=open("client.log","w"),stderr=subprocess.STDOUT)
    ok=False
    for _ in range(45):
        time.sleep(2)
        if open("server.log").read().count("logged in with entity id")>n0: ok=True;break
        if cl.poll() is not None: break
    t0=time.time();k=0
    def shots(tag,secs,n):
        for i in range(n):
            run(f"import -window root {name}-{tag}{i}.png",shell=True);time.sleep(secs/n)
    if ok: time.sleep(.6);shots("first",3,3)
    time.sleep(14 if ok else 0)
    if ok: say("hold");time.sleep(1.2);shots("conf",2,2);time.sleep(3.2);shots("load",3,8);time.sleep(9)
    run("xdotool keydown Tab",shell=True);time.sleep(2);run(f"import -window root {name}-tab.png",shell=True);cl.kill();cl.wait();time.sleep(2)
    print("RESULT",name,"joined" if ok else "NOT JOINED",flush=True)
    if not ok: print("\n".join("LOG "+l[:220] for l in open("client.log").read().split("\n") if "ERROR" in l or "rror:" in l or "ncompatible" in l or "requires" in l)[:1800],flush=True)
    else: print("\n".join("LOG "+l[:220] for l in open("client.log").read().split("\n") if "shader" in l.lower() or "resource pack" in l.lower())[:900],flush=True)
have={n[len("minecraft/lang/"):-5] for n in json.loads(raw)["objects"] if n.startswith("minecraft/lang/")};mine={n.split("/")[-1][:-5] for n in zipfile.ZipFile("p.zip").namelist() if "minecraft/lang/" in n}
print("LANG missing",sorted(have-mine),"extra",sorted(mine-have))
say("gamemode spectator @a");say("gamerule doMobSpawning false");say("gamerule spawn_mobs false");say("kill @e[type=!player]")
os.makedirs("nat",exist_ok=True)
LIST=sys.argv[1].split(",")
play("vanilla",[],False);play("fabric",[])
for s_ in LIST:
    f=mod(s_)
    if f is None: print("RESULT",s_,"has no version for 26.3",flush=True);continue
    play(s_,f)
every=sorted({p for v in got.values() if v for p in v});play("everything",every)
say("stop")
