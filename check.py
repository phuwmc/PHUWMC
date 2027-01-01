import json,urllib.request,zipfile,subprocess,re,sys
g=lambda u:urllib.request.urlopen(u).read()
v=next(x for x in json.loads(g("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))["versions"] if x["id"]=="26.3")
open("c.jar","wb").write(g(json.loads(g(v["url"]))["downloads"]["client"]["url"]))
z=zipfile.ZipFile("c.jar")
WANT=(b"cleanupAfterDisconnect",b"clearClientLevel",b"popAll",b"DownloadedPackSource",b"clearLevel")
names=[n for n in z.namelist() if n.startswith("net/minecraft/client") and n.endswith(".class") and any(w in z.read(n) for w in WANT)]
print("CLASSES",names)
for n in names:
    out=subprocess.run(["javap","-p","-c","-cp","c.jar",n[:-6].replace("/",".")],capture_output=True,text=True).stdout
    m="";hits={};calls={}
    for l in out.split("\n"):
        if re.match(r"  \S.*[;{]?$",l) and "(" in l and not l.startswith("   "): m=l.strip()
        c=re.search(r"// (?:Interface)?Method (\S+)",l)
        if c: calls.setdefault(m,[]).append(c[1].split("/")[-1][:110])
    for m,cs in calls.items():
        if any(k in c for c in cs for k in("cleanupAfterDisconnect","clearClientLevel","popAll","clearPacks","allowServerPacks","configureForServer")) or re.search(r"(cleanupAfterDisconnect|clearClientLevel|handleConfigurationStart|popAll|pushPack|pushPack|pushNewPack|configureFor|disconnect\(|scheduleReload|startReload)",m): print("\n##",n.split("/")[-1],m); [print("   ",c) for c in cs]
