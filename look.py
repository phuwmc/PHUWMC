import json,urllib.request,zipfile,subprocess,re
g=lambda u:urllib.request.urlopen(u).read()
v=next(x for x in json.loads(g("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"))["versions"] if x["id"]=="26.3")
open("c.jar","wb").write(g(json.loads(g(v["url"]))["downloads"]["client"]["url"]))
z=zipfile.ZipFile("c.jar")
print("## net shaders",[n for n in z.namelist() if "/shaders/" in n or "post_effect" in n or n.endswith("background.png") or "panorama" in n.lower()])
for n in ["net/minecraft/client/renderer/RenderPipelines","net/minecraft/client/renderer/Panorama","net/minecraft/client/renderer/CubeMap","net/minecraft/client/renderer/BindGroupLayouts"]:
    if n+".class" not in z.namelist(): print("NONE",n);continue
    o=subprocess.run(["javap","-p","-c","-constants","-cp","c.jar",n.replace("/",".")],capture_output=True,text=True).stdout
    print("##",n)
    for l in o.split("\n"):
        if re.match(r"  \S",l): print(">",l.strip()[:150])
        c=re.search(r"// ((?:Interface)?Method|String|Field|float|int|double) (.*)",l)
        if c: print(" ",c[1][:5],c[2].split(":")[0].split("/")[-1][:90] if c[1]!="String" else c[2][:90])
