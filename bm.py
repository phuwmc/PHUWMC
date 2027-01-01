import json,urllib.request,urllib.parse as up,os,subprocess,time,zipfile,base64,glob,hashlib
UA={"User-Agent":"phuwmc/PHUWMC pack check"}
get=lambda u:urllib.request.urlopen(urllib.request.Request(u,headers=UA)).read()
vs=json.loads(get("https://api.modrinth.com/v2/project/bettermodel/version?"+up.urlencode({"game_versions":'["26.3"]'})))
for v in vs[:30]: print("VER",v["version_number"],v["version_type"],v["date_published"][:10],v["loaders"])
b=json.loads(get("https://fill.papermc.io/v3/projects/paper/versions/26.3/builds/latest"));jar=get(b["downloads"]["server:default"]["url"])
pick={}
for v in vs:
    if "paper" in v["loaders"] and v["version_number"].split("-")[0] in("3.8.0","3.9.0") and v["version_type"]=="release": pick.setdefault(v["version_number"],v)
print("PICK",list(pick))
seen={}
def go(tag,v,extra):
    d="s-"+tag;os.makedirs(d+"/plugins/BetterModel/models",exist_ok=True);open(d+"/server.jar","wb").write(jar)
    f=next((x for x in v["files"] if x["primary"]),v["files"][0]);open(d+"/plugins/bm.jar","wb").write(get(f["url"]))
    raw=open("hunter.bbmodel").read();open(d+"/plugins/BetterModel/models/hunter.bbmodel","w").write(raw)
    if extra: open(d+"/plugins/BetterModel/models/aaa.bbmodel","w").write(raw)
    open(d+"/eula.txt","w").write("eula=true\n");open(d+"/server.properties","w").write("online-mode=false\nlevel-type=minecraft\\:flat\nview-distance=3\n")
    p=subprocess.Popen(["java","-Xmx1500m","-jar","server.jar","nogui"],cwd=d,stdin=subprocess.PIPE,stdout=open(tag+".log","w"),text=True)
    for _ in range(90):
        if "Done (" in open(tag+".log").read(): break
        time.sleep(2)
    time.sleep(8);p.stdin.write("stop\n");p.stdin.flush();p.wait()
    for l in open(tag+".log"):
        if "etterModel" in l and "library" not in l and "Reloc" not in l: print("LOG",tag,l.strip()[:200])
    z=zipfile.ZipFile(d+"/plugins/BetterModel/build.zip");names=z.namelist()
    its=[x for x in names if "/items/" in x and "/items/a/" not in x];seen[tag]=its
    print("ITEMS",tag,len(names),len(its),[x.split("/")[-1][:12] for x in sorted(its)])
    print("SHAPE",tag,sorted({"/".join(x.split("/")[:-1]) for x in names}))
    return z
V=list(pick.values());v39=pick.get("3.9.0");v38=pick.get("3.8.0")
z=go("one",v39,False);go("two",v39,True)
if v38: go("three",v38,False)
print("SAME with another",set(seen["one"])<=set(seen["two"]),"SAME 3.8",set(seen["one"])==set(seen.get("three",[])))
import io,re as r_
out=io.BytesIO();w=zipfile.ZipFile(out,"w",zipfile.ZIP_DEFLATED);want=set(x for x in z.namelist() if "/items/b/" in x or "/models/b/" in x or x=="pack.mcmeta")
for x in list(want):
    for t in r_.findall(r'"([a-z_]+):(item/[^"]+|b/[^"]+)"',z.read(x).decode()):
        for c in(f"assets/{t[0]}/textures/{t[1]}.png",f"assets/{t[0]}/textures/{t[1]}.png.mcmeta",f"assets/{t[0]}/models/{t[1]}.json"):
            if c in z.namelist(): want.add(c)
for x in z.namelist():
    if "atlases" in x: want.add(x)
for x in sorted(want): w.writestr(x,z.read(x));print("WANT",x,len(z.read(x)))
print("EX",z.read(sorted(x for x in want if "/items/b/" in x)[0]).decode(),z.read("assets/bettermodel/models/b/a.json").decode()[:600]);print("META",z.read("pack.mcmeta").decode()[:800])
w.close();b=base64.b64encode(out.getvalue()).decode();print("PICTURE hunterzip");[print(b[i:i+2000]) for i in range(0,len(b),2000)];print("END hunterzip")
