"""Prueba las reglas contra el emulador: firebase emulators:exec --only firestore --project demo-flux 'python3 rules_test.py'"""
import base64, datetime as d, json, sys, urllib.error, urllib.request
B = 'http://127.0.0.1:8080/v1/projects/demo-flux/databases/(default)/documents'
R = 'projects/demo-flux/databases/(default)/documents/'
b64 = lambda o: base64.urlsafe_b64encode(json.dumps(o).encode()).decode().rstrip('=')
# «ana» entra con ana@x.cl comprobado; con «?» el correo no está comprobado; con «anon» no hay correo (equipo con código)
def tok(u):
    n = u.strip('?'); mail = {} if n.startswith('anon') else {'email': n.capitalize() + '@x.cl', 'email_verified': not u.endswith('?')}
    return b64({'alg': 'none'}) + '.' + b64({**mail, 'sub': n, 'user_id': n, 'aud': 'demo-flux', 'iss': 'https://securetoken.google.com/demo-flux', 'iat': 0, 'exp': 9999999999}) + '.'
def req(u, method, path, body=None):
    h = {'Content-Type': 'application/json'}
    if u: h['Authorization'] = 'Bearer ' + (u if u == 'owner' else tok(u))
    try:
        with urllib.request.urlopen(urllib.request.Request(B + path, json.dumps(body).encode() if body else None, h, method=method)) as r: return r.status
    except urllib.error.HTTPError as e: return e.code
def val(x): return {'booleanValue': x} if isinstance(x, bool) else {'timestampValue': x.strftime('%Y-%m-%dT%H:%M:%SZ')} if isinstance(x, d.datetime) else {'stringValue': x}
def w(p, **f): return {'update': {'name': R + p, 'fields': {k: val(v) for k, v in f.items()}}}
def commit(u, *ws): return req(u, 'POST', ':commit', {'writes': list(ws)})
H, H2 = 'hogar' + 'a' * 20, 'hogar' + 'b' * 20
now = d.datetime.now(d.timezone.utc).replace(tzinfo=None); m = lambda n: now + d.timedelta(minutes=n)
bad = 0
def check(name, got, ok):
    global bad
    good = (got == 200) == ok and got in (200, 403); bad += not good
    print('ok  ' if good else 'MAL ', name, got)
req('owner', 'POST', ':commit', {'writes': [w('invited/ana@x.cl', admin=True), w('invited/eva@x.cl', at='x'), w('invited/leo@x.cl', at='x')]})
def new(u, h, mail=None): n = u.strip('?'); return commit(u, w('homes/' + h, owner=n, mail=mail or n + '@x.cl'), w(f'homes/{h}/members/{n}', name='tv'))
check('no invitado crea hogar', new('zoe', 'z' * 25), False)
check('no invitado con el correo de otro', new('zoe', 'z' * 25, 'ana@x.cl'), False)
check('invitado sin comprobar su correo', new('leo?', 'l' * 25), False)
check('equipo sin cuenta crea hogar', new('anonx', 'x' * 25, 'ana@x.cl'), False)
check('crear hogar', commit('ana', w('homes/' + H, owner='ana', mail='ana@x.cl'), w(f'homes/{H}/members/ana', name='tv')), True)
check('otro hogar', commit('eva', w('homes/' + H2, owner='eva', mail='eva@x.cl'), w(f'homes/{H2}/members/eva', name='tv')), True)
check('crear hogar a nombre de otro', commit('eva', w('homes/' + 'c' * 25, owner='ana', mail='ana@x.cl'), w('homes/' + 'c' * 25 + '/members/eva', name='x')), False)
check('hogar sin miembro', commit('eva', w('homes/' + 'd' * 25, owner='eva', mail='eva@x.cl')), False)
check('entrar sin código', commit('eva', w(f'homes/{H}/members/eva', name='x')), False)
check('adueñarse de un hogar ajeno', commit('eva', w('homes/' + H, owner='eva', mail='eva@x.cl'), w(f'homes/{H}/members/eva', name='x')), False)
P = f'homes/{H}/profiles/p1'
check('miembro escribe perfil', commit('ana', w(P, name='Ana')), True)
check('miembro escribe avance', commit('ana', w(P + '/progress/k1', t='x')), True)
check('colección desconocida', commit('ana', w(P + '/otra/k1', t='x')), False)
L = f'homes/{H}/lists/l1'
check('miembro guarda lista', commit('ana', w(L, url='x')), True)
check('miembro lee listas', req('ana', 'GET', f'/homes/{H}/lists'), True)
check('ajeno lee lista', req('eva', 'GET', '/' + L), False)
check('ajeno lista las listas', req('eva', 'GET', f'/homes/{H}/lists'), False)
check('ajeno cambia lista', commit('eva', w(L, url='y')), False)
check('sin entrar lee lista', req(None, 'GET', '/' + L), False)
check('miembro guarda ajustes', commit('ana', w(f'homes/{H}/config/app', theme='x')), True)
check('ajeno lee ajustes', req('eva', 'GET', f'/homes/{H}/config/app'), False)
check('ajeno lee perfil', req('eva', 'GET', '/' + P), False)
check('ajeno lista avance', req('eva', 'GET', '/' + P + '/progress'), False)
check('ajeno escribe avance', commit('eva', w(P + '/progress/k1', t='y')), False)
check('sin entrar', req(None, 'GET', '/' + P), False)
check('ajeno crea código', commit('eva', w('pairs/ABCDEFG2', home=H, expires=m(5))), False)
check('código demasiado largo en el tiempo', commit('ana', w('pairs/ABCDEFG3', home=H, expires=m(60))), False)
check('miembro crea código', commit('ana', w('pairs/ABCDEFG2', home=H, expires=m(9))), True)
check('listar códigos', req('eva', 'GET', '/pairs'), False)
check('código de otro hogar', commit('anonbeto', w(f'homes/{H2}/members/anonbeto', name='x', code='ABCDEFG2')), False)
check('agregar a otra persona', commit('anonbeto', w(f'homes/{H}/members/otro', name='x', code='ABCDEFG2')), False)
req('owner', 'POST', ':commit', {'writes': [w('pairs/VENCED22', home=H, expires=m(-1))]})
check('código vencido', commit('anonbeto', w(f'homes/{H}/members/anonbeto', name='x', code='VENCED22')), False)
check('código inexistente', commit('anonbeto', w(f'homes/{H}/members/anonbeto', name='x', code='ZZZZZZZZ')), False)
check('código bueno', commit('anonbeto', w(f'homes/{H}/members/anonbeto', name='cel', code='ABCDEFG2')), True)
check('el nuevo lee', req('anonbeto', 'GET', '/' + P + '/progress'), True)
check('cuenta a hogar propio', commit('ana', w('accounts/ana', home=H)), True)
check('cuenta a hogar ajeno', commit('eva', w('accounts/eva', home=H)), False)
check('leer cuenta ajena', req('eva', 'GET', '/accounts/ana'), False)
check('dejar de compartir', req('anonbeto', 'DELETE', f'/homes/{H}/members/anonbeto'), True)
check('ya fuera no lee', req('anonbeto', 'GET', '/' + P), False)
# invitaciones
check('administra: ve la lista', req('ana', 'GET', '/invited'), True)
check('invitado ve la lista', req('eva', 'GET', '/invited'), False)
check('invitado se ve a sí mismo', req('eva', 'GET', '/invited/eva@x.cl'), True)
check('invitado mira a otro', req('eva', 'GET', '/invited/ana@x.cl'), False)
check('sin comprobar pregunta', req('eva?', 'GET', '/invited/eva@x.cl'), False)
check('invitado invita', commit('eva', w('invited/zoe@x.cl', at='x')), False)
check('no invitado se invita solo', commit('zoe', w('invited/zoe@x.cl', at='x')), False)
check('invitado se hace administrador', commit('eva', w('invited/eva@x.cl', admin=True)), False)
check('administra: invita', commit('ana', w('invited/zoe@x.cl', at='x')), True)
check('administra: nombra otro administrador', commit('ana', w('invited/kim@x.cl', admin=True)), False)
check('administra: correo con mayúsculas', commit('ana', w('invited/Kim@x.cl', at='x')), False)
check('la invitada nueva entra', new('zoe', 'z' * 25), True)
Z = 'homes/' + 'z' * 25
commit('zoe', w('pairs/ZEEEEEEE', home='z' * 25, expires=m(9)))
check('equipo con código de la invitada', commit('anonz', w(Z + '/members/anonz', name='tv', code='ZEEEEEEE')), True)
check('invitado saca a otro', req('eva', 'DELETE', '/invited/zoe@x.cl'), False)
check('administra: saca', req('ana', 'DELETE', '/invited/zoe@x.cl'), True)
check('la que salió ya no lee', req('zoe', 'GET', '/' + Z + '/lists'), False)
check('su equipo con código tampoco', req('anonz', 'GET', '/' + Z + '/lists'), False)
check('la que salió no escribe', commit('zoe', w(Z + '/config/app', a='x')), False)
check('nadie saca al administrador', req('ana', 'DELETE', '/invited/ana@x.cl'), False)
print('fallas:', bad); sys.exit(bad > 0)
