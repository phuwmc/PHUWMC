git add -A; git commit -qm "${1:-Again}"; git push -q origin HEAD:debug/pack-check 2>&1 | grep -v remote; H=$(git rev-parse HEAD); for i in $(seq 1 20); do id=$(gh run list --repo phuwmc/PHUWMC --commit $H --workflow check.yml --json databaseId --jq '.[0].databaseId'); [ -n "$id" ] && break; sleep 5; done
timeout ${T:-500} gh run watch $id --repo phuwmc/PHUWMC >/dev/null 2>&1; gh run view $id --repo phuwmc/PHUWMC --log 2>/dev/null | cut -f3- | cut -c30- > ../pd.log
python3 - <<'P'
import re,base64
t=open('../pd.log',errors='replace').read()
for n in re.findall(r'^PICTURE ([\w-]+)$',t,re.M):
    m=re.search(rf'^PICTURE {n}\n(.*?)^END {n}$',t,re.S|re.M)
    if m: open(f'../pd-{n}.png','wb').write(base64.b64decode(re.sub(r'\s','',m[1]))); print('picture',n)
P
