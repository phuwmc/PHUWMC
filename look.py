import json,urllib.request,zipfile,subprocess,re
g=lambda u:urllib.request.urlopen(u).read()
v=next(x for x in json.loads(g("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))["versions"] if x["id"]=="26.3")
open("c.jar","wb").write(g(json.loads(g(v["url"]))["downloads"]["client"]["url"]))
z=zipfile.ZipFile("c.jar");S="net/minecraft/client/gui/screens/"
for n in [S+"LevelLoadingScreen",S+"Screen","net/minecraft/client/multiplayer/ServerReconfigScreen",S+"multiplayer/ServerReconfigScreen",S+"GenericMessageScreen",S+"ConnectScreen",S+"ProgressScreen","net/minecraft/client/renderer/Panorama","net/minecraft/client/renderer/PanoramaRenderer","net/minecraft/client/renderer/CubeMap"]:
    if n+".class" not in z.namelist(): print("NONE",n); continue
    o=subprocess.run(["javap","-p","-c","-constants","-cp","c.jar",n.replace("/",".")],capture_output=True,text=True).stdout; m=""
    print("##",n)
    for l in o.split("\n"):
        if re.match(r"  \S",l): m=l.strip()
        if re.search(r"ackground|anorama|enderContents|extract|tick|<clinit>|static \{|init\(|title",m) or "Screen(" in m:
            if l.strip()==m: print("\n>",m[:170])
            c=re.search(r"// ((?:Interface)?Method|String|Field|float|int) (.*)",l)
            if c: print("   ",c[1][:6],c[2][:150])
            elif re.search(r"\b(ldc|bipush|sipush|iconst|fconst)",l): print("    #",l.split(":",1)[1].strip()[:60])
