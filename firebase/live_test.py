"""SSL_CERT_FILE=/etc/ssl/cert.pem python3 live_test.py — recorrido real contra el proyecto (lee la clave de local.properties) y borra todo lo que crea."""
import json, os, random, secrets, urllib.error, urllib.request, datetime as d
here = os.path.dirname(os.path.abspath(__file__))
cfg = dict(l.strip().split('=', 1) for l in open(os.path.join(here, '..', 'local.properties')) if l.startswith('flux.fb.'))
K, P = cfg['flux.fb.key'], cfg['flux.fb.project']
R = f'projects/{P}/databases/(default)/documents/'; B = 'https://firestore.googleapis.com/v1/' + R
def call(url, body=None, t=None, method=None):
    h = {'Content-Type': 'application/json'}
    if t: h['Authorization'] = 'Bearer ' + t
    try:
        with urllib.request.urlopen(urllib.request.Request(url, json.dumps(body).encode() if body is not None else None, h, method=method), timeout=20) as r: return r.status, json.load(r)
    except urllib.error.HTTPError as e: return e.code, json.load(e)
auth = lambda op, b: call(f'https://identitytoolkit.googleapis.com/v1/accounts:{op}?key={K}', b)
def user():
    o = auth('signUp', {'returnSecureToken': True})[1]; return o['localId'], o['idToken']
def w(p, **f): return {'update': {'name': R + p, 'fields': {k: ({'timestampValue': v.strftime('%Y-%m-%dT%H:%M:%SZ')} if isinstance(v, d.datetime) else {'stringValue': v}) for k, v in f.items()}}}
def commit(t, *ws): return call(B[:-1] + ':commit', {'writes': list(ws)}, t)
(u1, t1), (u2, t2) = user(), user()
h = secrets.token_hex(16); code = ''.join(random.choice('ABCDEFGHJKLMNPQRSTUVWXYZ23456789') for _ in range(8))
print('código inexistente', call(B + 'pairs/' + code, t=t1)[0], '(404)')
print('crear hogar', commit(t1, w('homes/' + h, owner=u1), w(f'homes/{h}/members/{u1}', name='A'))[0], '(200)')
print('avance', commit(t1, w(f'homes/{h}/profiles/p/progress/k', title='prueba'))[0], '(200)')
print('ajeno lee', call(B + f'homes/{h}/profiles/p/progress/k', t=t2)[0], '(403)')
print('crear código', commit(t1, w('pairs/' + code, home=h, expires=d.datetime.now(d.timezone.utc) + d.timedelta(minutes=9)))[0], '(200)')
print('entrar con código', commit(t2, w(f'homes/{h}/members/{u2}', name='B', code=code))[0], '(200)')
print('el segundo lee', call(B + f'homes/{h}/profiles/p/progress/k', t=t2)[0], '(200)')
for p in (f'pairs/{code}', f'homes/{h}/profiles/p/progress/k', f'homes/{h}/members/{u2}', f'homes/{h}/members/{u1}'): print('limpiar', call(B + p, t=t1, method='DELETE')[0])
for t in (t1, t2): auth('delete', {'idToken': t})
