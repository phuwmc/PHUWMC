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
for n,v in pick.items():
    d="s-"+n;os.makedirs(d+"/plugins/BetterModel/models",exist_ok=True);open(d+"/server.jar","wb").write(jar)
    f=next((x for x in v["files"] if x["primary"]),v["files"][0]);open(d+"/plugins/bm.jar","wb").write(get(f["url"]))
    open(d+"/plugins/BetterModel/models/hunter.bbmodel","wb").write(open("hunter.bbmodel","rb").read())
    open(d+"/eula.txt","w").write("eula=true\n");open(d+"/server.properties","w").write("online-mode=false\nlevel-type=minecraft\\:flat\nview-distance=3\n")
    p=subprocess.Popen(["java","-Xmx1500m","-jar","server.jar","nogui"],cwd=d,stdin=subprocess.PIPE,stdout=open(n+".log","w"),text=True)
    for _ in range(90):
        if "Done (" in open(n+".log").read(): break
        time.sleep(2)
    time.sleep(6)
    for c in("bettermodel reload",): p.stdin.write(c+"\n");p.stdin.flush()
    time.sleep(12);p.stdin.write("stop\n");p.stdin.flush();p.wait()
    for l in open(n+".log"):
        if "etterModel" in l or "ERROR" in l: print("LOG",n,l.strip()[:220])
    zs=glob.glob(d+"/plugins/BetterModel/**/*.zip",recursive=True)+glob.glob(d+"/BetterModel/**/*.zip",recursive=True);print("ZIPS",n,zs)
    for zf in zs:
        z=zipfile.ZipFile(zf);names=[x for x in z.namelist() if not x.endswith("/")];print("COUNT",n,zf,len(names),sum(i.file_size for i in z.infolist()))
        for x in names:
            if "demon" in x: continue
            print("FILE",n,x,len(z.read(x)),hashlib.sha1(z.read(x)).hexdigest()[:10])
        raw=open(zf,"rb").read();print("PICTURE bm"+n.replace(".","")+str(zs.index(zf)));print(base64.b64encode(raw).decode());print("END bm"+n.replace(".","")+str(zs.index(zf)))
    for g in glob.glob(d+"/plugins/BetterModel/models/*"): print("MODELS",n,g)
    print("CFG",n,open(d+"/plugins/BetterModel/config.yml").read()[:0])
