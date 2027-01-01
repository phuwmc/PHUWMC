import json,urllib.request,zipfile,subprocess,re
g=lambda u:urllib.request.urlopen(u).read()
v=next(x for x in json.loads(g("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))["versions"] if x["id"]=="26.3")
open("c.jar","wb").write(g(json.loads(g(v["url"]))["downloads"]["client"]["url"]))
z=zipfile.ZipFile("c.jar")
for n in z.namelist():
    if not n.endswith(".class"): continue
    b=z.read(n)
    if not(b"GlobalSettingsUniform" in b or n.endswith("/LevelLoadTracker.class") or n.endswith("client/Minecraft.class") or n.endswith("multiplayer/ClientLevel.class") or n.endswith("gui/font/FontTexture.class") or n.endswith("glyphs/BakedSheetGlyph.class") or (b"multiplayer/ServerReconfigScreen" in b)): continue
    o=subprocess.run(["javap","-p","-c","-constants","-cp","c.jar",n[:-6].replace("/",".")],capture_output=True,text=True).stdout; m="";buf=[];big=n.endswith("client/Minecraft.class") or n.endswith("ClientLevel.class")
    print("##",n)
    def flush():
        t="\n".join(buf)
        if re.search(r"GlobalSettingsUniform|getGameTime|hasProgress|serverProgress|ServerReconfigScreen|tickTime|FontTexture|UVert|LevelLoadTracker\(",m+t) and(not big or re.search(r" tick\(|tickTime|renderFrame|getGameTime",m)): print("\n>",m[:200]);print(t[:5000])
    for l in o.split("\n"):
        if re.match(r"  \S",l): flush();m=l.strip();buf=[]
        elif "//" in l or re.search(r"if|goto|const|push|f(add|sub|div|mul)|l(add|rem|cmp)",l): buf.append("   "+re.sub(r"^\s*\d+: ","",l).strip()[:170])
    flush()
