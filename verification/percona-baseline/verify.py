"""Reproduce fixed synthetic fixtures. Does not overwrite the reference outputs."""
import base64,hashlib,json,pathlib,subprocess,sys,difflib
root=pathlib.Path(__file__).resolve().parent
def run(args,data=b''):
    return subprocess.run(args, cwd=root, input=data, stdout=subprocess.PIPE, check=True).stdout
def same(name,data):
    ref=(root/name).read_text(encoding='utf-8').splitlines()
    now=data.decode('utf-8').splitlines()
    if now!=ref:
        print('\n'.join(difflib.unified_diff(ref, now, 'expected', 'actual',lineterm='')))
        raise SystemExit(1)
    print(name,len(ref),'OK')
def java(jar):
    jar=pathlib.Path(jar).resolve()
    if hashlib.sha256(jar.read_bytes()).hexdigest()!='e3e884cc2269952d961495285aa3584ad9f8d0eb66f140ee4b41981769b4d8d3':
        raise SystemExit('Expected the exact Maven Central Druid 1.2.27 jar')
    data=b''.join(c['name'].encode()+b'\t'+base64.b64encode(c['sql'].encode())+b'\n' for c in cases)
    same('druid.tsv',run(['java','-cp',str(jar),'DruidProbe.java'],data))
raw=(root/'cases.jsonl').read_bytes()
cases=[json.loads(s) for s in raw.splitlines()]
assert len(cases)==len(set(c['name'] for c in cases))==60
out=run(['go','run','-mod=readonly','probe.go'],raw)
same('expected.jsonl',out)
for row in map(json.loads,out.splitlines()):
    assert hashlib.md5(row['fingerprint'].encode('utf-8'), usedforsecurity=False).hexdigest()[-16:].upper()==row['id']
print('60/60 query IDs independently checked')
if len(sys.argv)>1: java(sys.argv[1])
