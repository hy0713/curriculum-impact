"""维护前后只读快照核对，避免测试污染用户主库。"""
import hashlib,json,sys,urllib.request
from pathlib import Path
base='http://127.0.0.1:8080/api'
def get(path):return json.load(urllib.request.urlopen(base+path))
data={'workspace':get('/workspace'),'scenarios':get('/scenarios')}
raw=json.dumps(data,sort_keys=True,ensure_ascii=False,separators=(',',':')).encode()
path=Path(sys.argv[2]) if len(sys.argv)>2 else Path('.runtime/main-before.json')
if sys.argv[1]=='snapshot':path.write_bytes(raw)
else:assert path.read_bytes()==raw,'User database contents changed during the audit'
print(sys.argv[1],hashlib.sha256(raw).hexdigest())
