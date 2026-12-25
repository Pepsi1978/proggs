# Gelaufen am 25.12.2026 mit Blender 5.3.1 (12 Wuerfe: 0 schwebend, 0 Grad Luecke). Netze aus Unreal per StaticMeshExporterOBJ, Achsen ueber die Bounds zugeordnet
"""Steinring der Feuerstelle mit echter Physik legen (Blender, ohne Fenster). Zwei Lagen Bruch- und Rundsteine, vorn ein angelehnter Stein.
blender --background --factory-startup --python feuerstelle.py -- [saat] [probe]
Liest  Zwischenspeicher/feuer_steine/*.npz (v = Punkte in cm, Unreal-Achsen; f = Dreiecke) und boden.json (x0, y0, schritt, h[][] in cm, Ursprung = Feuermitte)
Schreibt lage_<saat>.json: je Stein Name, Lage 4x4 (Unreal, cm), Kontakte; dazu Pruefbild. probe = Ersatzsteine ohne Unreal"""
import bpy,sys,json,math,random,glob,os,numpy as np
from mathutils import Matrix,Vector,Euler; from mathutils.bvhtree import BVHTree
a=sys.argv[sys.argv.index('--')+1:] if '--' in sys.argv else []; SAAT=int(a[0]) if a else 1; PROBE='probe' in a
D='PROJEKT/steine/'; rnd=random.Random(SAAT); nr=np.random.default_rng(SAAT)
for o in list(bpy.data.objects): bpy.data.objects.remove(o,do_unlink=True)
S=.01; YF=np.array([1,-1,1.])                                  # Unreal cm (linkshaendig) -> Blender m (rechtshaendig): Y spiegeln
def netz(name,v,f):
    m=bpy.data.meshes.new(name); m.from_pydata([tuple(p) for p in v],[],[tuple(int(k) for k in t) for t in f]); m.update(); return m
def huelle(v):                                                 # konvexe Huelle, 1,2 % kleiner: sichtbare Netze beruehren sich dann wirklich statt mit Luftspalt
    k=np.arange(170)+.5; ph=np.arccos(1-2*k/170); th=np.pi*(1+5**.5)*k; d=np.c_[np.cos(th)*np.sin(ph),np.sin(th)*np.sin(ph),np.cos(ph)]     # aeusserster Punkt je Richtung: rund 100 Punkte statt Tausender
    return v[np.unique(np.argmax(v@d.T,axis=0))]
# ---------- Steine laden ----------
arten={}
if PROBE:
    for n in range(7):
        bpy.ops.mesh.primitive_ico_sphere_add(subdivisions=4,radius=1); o=bpy.context.object; v=np.array([q.co for q in o.data.vertices]); f=[p.vertices[:] for p in o.data.polygons]; bpy.data.objects.remove(o,do_unlink=True)
        for _ in range(9): d=nr.normal(size=3); d/=np.linalg.norm(d); s=v@d; c=nr.uniform(.55,.85); v=v-np.outer(np.maximum(s-c,0),d)
        arten[f'probe{n}']=(v*np.array([18,12,9.])*nr.uniform(.8,1.2,3),np.array(f))
else:
    for p in sorted(glob.glob(D+'*.npz')): z=np.load(p); arten[os.path.basename(p)[:-4]]=(z['v'].astype(float),z['f'])
def bereite(v):                                                # Mitte und Hauptachsen: laengste Achse -> x, kuerzeste -> z
    c=(v.max(0)+v.min(0))/2; w,A=np.linalg.eigh(np.cov((v-c).T)); A=A[:,::-1]; A[:,2]=np.cross(A[:,0],A[:,1]); return c,A,(v-c)@A
geo={}
for n,(v,f) in arten.items():
    v=v*YF; c,A,q=bereite(v); geo[n]=dict(c=c,A=A,q=q,f=f[:,::-1],mass=q.max(0)-q.min(0))
# ---------- Boden ----------
if PROBE or not os.path.exists(D+'boden.json'): x0=y0=-150; st=5; H=np.fromfunction(lambda j,i:.03*(i*5-150)+1.2*np.sin(i*.4)*np.cos(j*.33),(61,61))
else: b=json.load(open(D+'boden.json')); x0,y0,st,H=b['x0'],b['y0'],b['schritt'],np.array(b['h'],float)
ny,nx=H.shape; V=[((x0+i*st)*S,-(y0+j*st)*S,H[j,i]*S) for j in range(ny) for i in range(nx)]; F=[(j*nx+i,(j+1)*nx+i,(j+1)*nx+i+1,j*nx+i+1) for j in range(ny-1) for i in range(nx-1)]
bo=bpy.data.objects.new('Boden',netz('Boden',V,F)); bpy.context.collection.objects.link(bo)
def hoehe(x,y): i,j=(x-x0)/st,(y-y0)/st; i0,j0=int(np.clip(i,0,nx-2)),int(np.clip(j,0,ny-2)); u,w=i-i0,j-j0; return (H[j0,i0]*(1-u)+H[j0,i0+1]*u)*(1-w)+(H[j0+1,i0]*(1-u)+H[j0+1,i0+1]*u)*w
sc=bpy.context.scene; bpy.ops.rigidbody.world_add(); rw=sc.rigidbody_world; rw.substeps_per_frame=12; rw.solver_iterations=30; rw.point_cache.frame_end=2000
def starr(o,aktiv,form,masse=1.0):
    bpy.context.view_layer.objects.active=o; bpy.ops.object.select_all(action='DESELECT'); o.select_set(True); bpy.ops.rigidbody.object_add(type='ACTIVE' if aktiv else 'PASSIVE'); r=o.rigid_body
    r.collision_shape=form; r.friction=.92; r.restitution=0; r.use_margin=True; r.collision_margin=.0005
    if aktiv: r.mass=masse; r.linear_damping=.25; r.angular_damping=.45
starr(bo,False,'MESH')
steine=[]
def stein(art,laenge,x,y,z,gier,kipp=(0,0),dicke=1.0,rolle=''):
    g=geo[art]; s=laenge/g['mass'][0]*S; q=g['q']*s; o=bpy.data.objects.new(f'S{len(steine):02d}_{art}',netz(art,q,g['f'])); bpy.context.collection.objects.link(o)
    h=huelle(q)*.988; km=netz('H_'+o.name,h,[]); ko=bpy.data.objects.new('K_'+o.name,km); bpy.context.collection.objects.link(ko)
    ko.matrix_world=Matrix.Translation((x*S,-y*S,z*S))@Euler((math.radians(kipp[0]),math.radians(kipp[1]),-math.radians(gier))).to_matrix().to_4x4(); m=g['mass']*s; starr(ko,True,'CONVEX_HULL',float(np.prod(m))*.5*2700)
    steine.append(dict(o=o,k=ko,art=art,s=s,rolle=rolle)); return ko
def simuliere(n,kraft=0,zyl=0):
    import time; t0=time.time()
    feld=None; cy=None
    if kraft: bpy.ops.object.effector_add(type='FORCE',location=(0,0,(hoehe(0,0)+8)*S)); feld=bpy.context.object; feld.field.strength=-kraft; feld.field.falloff_power=0; feld.field.use_max_distance=True; feld.field.distance_max=1.2
    if zyl: bpy.ops.mesh.primitive_cylinder_add(radius=zyl*S,depth=1.2,vertices=48,location=(0,0,hoehe(0,0)*S)); cy=bpy.context.object; starr(cy,False,'CONVEX_HULL'); cy.rigid_body.friction=.2
    rw.point_cache.frame_start=1; rw.point_cache.frame_end=n; sc.frame_start=1; sc.frame_end=n; sc.frame_set(1); bpy.context.view_layer.update()
    for f in range(1,n+1): sc.frame_set(f)
    dg=bpy.context.evaluated_depsgraph_get(); M={t['k'].name:t['k'].evaluated_get(dg).matrix_world.copy() for t in steine}
    for x in(feld,cy):
        if x: bpy.data.objects.remove(x,do_unlink=True)
    sc.frame_set(1)
    for t in steine: t['k'].matrix_world=M[t['k'].name]
    bpy.context.view_layer.update(); bpy.ops.ptcache.free_bake_all(); print(f'Simulation {n} Bilder, {len(steine)} Steine: {time.time()-t0:.1f} s',flush=True)
# ---------- Plan (Winkel: 0 = Ost, 90 = Sued; VORN = Schauseite) ----------
VORN=float(os.environ.get('VORN','95'))
wahl=lambda *w:next((n for k in w for n in arten if k in n),None) or rnd.choice(list(arten))
alle=list(arten); gross=[n for n in alle if geo[n]['mass'][2]/geo[n]['mass'][0]<.85] or alle
rund=wahl(os.environ.get('RUND') or 'TIER1_001'); rosa=wahl(os.environ.get('ROSA') or 'Small_Granite')     # vorn ein ockerbrauner runder, daneben ein heller Granit
R0=25.0; ZIEL_L=(27,38)
def polar(v): return math.degrees(math.atan2(-v[1],v[0])),math.hypot(v[0],v[1])/S
def aktiv(t,an): t['k'].rigid_body.type='ACTIVE' if an else 'PASSIVE'; t['k'].rigid_body.collision_shape='CONVEX_HULL' if an else 'MESH'
def neu(art,laenge,M,rolle,an):                                 # M = Lage in Blender (m); passiv = echtes Netz, aktiv = Huelle
    g=geo[art]; s=laenge/g['mass'][0]*S; q=g['q']*s; o=bpy.data.objects.new(f'S{len(steine):02d}_{art}',netz(art,q,g['f'])); bpy.context.collection.objects.link(o); o.matrix_world=M
    k=bpy.data.objects.new('K_'+o.name,netz('H_'+o.name,huelle(q)*.99,[]) if an else netz('N_'+o.name,q,g['f'])); bpy.context.collection.objects.link(k); k.matrix_world=M; m=g['mass']*s; starr(k,an,'CONVEX_HULL' if an else 'MESH',float(np.prod(m))*.5*2700)
    t=dict(o=o,k=k,art=art,s=s,q=q,rolle=rolle); steine.append(t); return t
def weg_mit(t): steine.remove(t); bpy.data.objects.remove(t['o'],do_unlink=True); bpy.data.objects.remove(t['k'],do_unlink=True)
def fest(t):                                                    # gelegter Stein wird Teil des Rings: echtes Netz, unbeweglich
    M=t['k'].matrix_world.copy(); bpy.data.objects.remove(t['k'],do_unlink=True); k=bpy.data.objects.new('K_'+t['o'].name,netz('N_'+t['o'].name,t['q'],geo[t['art']]['f'])); bpy.context.collection.objects.link(k); k.matrix_world=M; t['o'].matrix_world=M; t['k']=k; starr(k,False,'MESH')
def lauf(n):                                                    # kurze Simulation; liefert Restbewegung der letzten Bilder in mm
    global rw
    rw.point_cache.frame_start=1; rw.point_cache.frame_end=n; sc.frame_start=1; sc.frame_end=n; sc.frame_set(1); an=[t for t in steine if t['k'].rigid_body.type=='ACTIVE']; vor={}
    for f in range(1,n+1):
        sc.frame_set(f)
        if f==n-6: dg=bpy.context.evaluated_depsgraph_get(); vor={t['k'].name:t['k'].evaluated_get(dg).matrix_world.copy() for t in an}
    dg=bpy.context.evaluated_depsgraph_get(); M={t['k'].name:t['k'].evaluated_get(dg).matrix_world.copy() for t in an}; sc.frame_set(1)
    for t in an: t['k'].matrix_world=M[t['k'].name]; t['o'].matrix_world=M[t['k'].name]
    bpy.context.view_layer.update(); bpy.ops.ptcache.free_bake_all(); return max([(M[a].translation-vor[a].translation).length*1000 for a in M] or [0])
def welt_p(t): M=np.array(t['k'].matrix_world); return t['q']@M[:3,:3].T+M[:3,3]
def baum(P,f): return BVHTree.FromPolygons([tuple(p) for p in P],[tuple(int(k) for k in z) for z in f])
def beruehrt(t,P=None,B=None):
    P=welt_p(t) if P is None else P; B=B or baum(P,geo[t['art']]['f']); r=[]
    for u in steine:
        if u is t or (u['k'].matrix_world.translation-Vector(P.mean(0))).length>.6: continue
        Bu=baum(welt_p(u),geo[u['art']]['f'])
        if B.overlap(Bu) or min((Bu.find_nearest(Vector(p),.05)[3] or 9 for p in P[::max(1,len(P)//350)]),default=9)<.003: r.append(u)
    return r
def luft(P): return min((p[2]/S-hoehe(p[0]/S,-p[1]/S)) for p in P[::2])        # tiefster Abstand zum Boden in cm
# ---- Ruhelagen: jeden Stein aus vier Haltungen auf ebenen Boden fallen lassen ----
bo.hide_set(True); bo.rigid_body.enabled=False; eb=bpy.data.objects.new('Eben',netz('Eben',[(-9,-9,5),(9,-9,5),(9,9,5),(-9,9,5)],[(0,1,2),(0,2,3)])); bpy.context.collection.objects.link(eb); starr(eb,False,'MESH'); ruhe={}; n=0
for a_ in arten:
    for kipp in((0,0),(180,0),(90,0),(0,90)): m=Matrix.Translation(((n%8)*.7-2.5,(n//8)*.7-1,5.22))@Euler((math.radians(kipp[0]),math.radians(kipp[1]),0)).to_matrix().to_4x4(); t=neu(a_,30,m,'probe',True); t['kipp']=kipp; n+=1
lauf(75)
for t in steine: z=t['k'].matrix_world.to_3x3().normalized(); h=np.ptp(welt_p(t)[:,2]); ruhe.setdefault(t['art'],[]).append((np.array(z),h/.30))
for t in list(steine): weg_mit(t)
bpy.data.objects.remove(eb,do_unlink=True); bo.rigid_body.enabled=True
for a_ in ruhe: ruhe[a_].sort(key=lambda x:x[1]); print(a_[-22:],'Hoehe/Laenge in Ruhe',[round(float(h),2) for _,h in ruhe[a_]])
def haltung(art,lage,gier,x,y):                                 # Ruhelage, laengste waagrechte Achse auf Gierwinkel, an die Bodenneigung angepasst
    R=ruhe[art][min(lage,len(ruhe[art])-1)][0]; q=geo[art]['q']@R.T; w_,E_=np.linalg.eigh(np.cov(q[:,:2].T)); a0=math.atan2(E_[1,1],E_[0,1]); z=-math.radians(gier)-a0; c,s=math.cos(z),math.sin(z); R=np.array([[c,-s,0],[s,c,0],[0,0,1]])@R
    e=12; nx_=(hoehe(x-e,y)-hoehe(x+e,y))/(2*e); ny_=-(hoehe(x,y-e)-hoehe(x,y+e))/(2*e); u=Vector((nx_,ny_,1)).normalized(); return np.array(Vector((0,0,1)).rotation_difference(u).to_matrix())@R
# ---- Untere Lage: Stein an Stein anlegen, 0,8 bis 1,8 cm in den Boden gedrueckt ----
def lege(art,l,lage,winkel,versatz,innen,sink):
    t=math.radians(winkel); er=np.array([math.cos(t),-math.sin(t),0]); s=l/geo[art]['mass'][0]*S; r=R0+10
    for _ in range(3): R=haltung(art,lage,winkel+90+versatz,r*math.cos(t),r*math.sin(t)); q=geo[art]['q']*s@R.T; r=(R0+innen)-(q@er).min()/S
    p=er*r*S; P=q+p; z=-luft(P)-sink; P[:,2]+=z*S; M=np.eye(4); M[:3,:3]=R; M[:3,3]=p+np.array([0,0,z*S]); return P,Matrix(M.tolist())
unten=[]; arten_l=list(arten); W0=VORN-10; w=W0; letzte=None
def waehle(verbot,liste): k=[a_ for a_ in liste if a_!=verbot] or liste; return rnd.choice(k)
kern=[a_ for a_ in arten_l if 'Mossy' in a_ or 'Granite' in a_ or 'Forest' in a_] or arten_l
while len(unten)<13:
    art=rund if not unten else waehle(letzte,kern); l=rnd.uniform(*ZIEL_L)*(1.0 if unten else 1.05); lage=0 if rnd.random()<.75 else 1; v_=rnd.uniform(-15,15); inn=rnd.uniform(-1.5,3.0); sk=rnd.uniform(.8,1.8)
    if not unten: P,M=lege(art,l,lage,w,v_*.4,inn,sk); f0=geo[art]['f']; unten.append(dict(P=P,w=w,B=baum(P,f0))); neu(art,l,M,'unten',False); letzte=art; continue
    def passt(wi,le):
        P,M=lege(art,le,lage,wi,v_,inn,sk); B_=baum(P,geo[art]['f']); return P,M,B_
    def anlegen(le):
        lo,hi=unten[-1]['w']+2,unten[-1]['w']+85
        for _ in range(13):
            m_=(lo+hi)/2; P,M,B_=passt(m_,le)
            if B_.overlap(unten[-1]['B']): lo=m_
            else: hi=m_
        P,M,B_=passt(lo+.05,le); return lo,P,M,B_
    wi,P,M,B_=anlegen(l); zu=len(unten)>3 and (wi>W0+300 or B_.overlap(unten[0]['B']))
    if zu and (B_.overlap(unten[0]['B']) or wi>W0+318):         # Schlussstein: Groesse so waehlen, dass er beide Nachbarn beruehrt
        lo,hi=9.0,42.0
        for _ in range(9):
            m_=(lo+hi)/2; wi,P,M,B_=anlegen(m_)
            if B_.overlap(unten[0]['B']): hi=m_
            else: lo=m_
        wi,P,M,B_=anlegen(hi); neu(art,hi,M,'unten',False); unten.append(dict(P=P,w=wi,B=B_)); print('Schlussstein',round(hi,1),'cm'); break
    neu(art,l,M,'unten',False); unten.append(dict(P=P,w=wi,B=B_)); letzte=art
# ---- Obere Lage: jeden Stein einzeln auf eine Fuge legen; behalten nur, was ruhig liegt und sich abstuetzt ----
N=len(unten); vorn=min(range(N),key=lambda i:abs(((unten[i]['w']+unten[(i+1)%N]['w']+(360 if i==N-1 else 0))/2-(VORN+34)+180)%360-180)); lueck=None
for i in range(N):
    a1=unten[i]['w']; b=((unten[(i+1)%N]['w']-a1)%360) or 40; mitte=a1+b/2; oz=max(unten[i]['P'][:,2].max(),unten[(i+1)%N]['P'][:,2].max())/S
    if i==vorn: lueck=mitte; continue
    best=None
    for versuch in range(8):
        art=waehle(letzte,arten_l); l=min(33,max(17,math.radians(b)*37*rnd.uniform(.85,1.12))); lage=0 if versuch<4 else 1; wi=mitte+rnd.uniform(-5,5); r=R0+rnd.uniform(8,13); t_=math.radians(wi); x,y=r*math.cos(t_),r*math.sin(t_)
        R=haltung(art,lage,wi+90+rnd.uniform(-25,25),x,y); M=np.eye(4); M[:3,:3]=R; q=geo[art]['q']*(l/geo[art]['mass'][0]*S)@R.T; M[:3,3]=[x*S,-y*S,oz*S-q[:,2].min()+.004]; t=neu(art,l,Matrix(M.tolist()),'oben',True); rest=lauf(42)
        P=welt_p(t); a_,r_=polar(t['k'].matrix_world.translation); lf=luft(P); nb=beruehrt(t,P); gut=(lf>3.5)*3+min(len(nb),4)+(rest<1.5)*2-abs(r_-r)*.12-abs((a_-wi+180)%360-180)*.05
        if best is None or gut>best[0]: best=(gut,art,l,t['k'].matrix_world.copy(),lf,len(nb),rest)
        weg_mit(t)
        if lf>3.5 and len(nb)>=3 and rest<1 and versuch>=1: break
    if best[4]>2 and best[5]>=2 and best[6]<3: t=neu(best[1],best[2],best[3],'oben',False); letzte=best[1]
# ---- vorn lehnt der helle Granit schraeg in der freien Fuge, dazu kleine Steine in den Aussenfugen ----
best=None
for versuch in range(8):
    wi=lueck+rnd.uniform(-5,5); t_=math.radians(wi); d=R0+rnd.uniform(15,21); x,y=d*math.cos(t_),d*math.sin(t_); l=rnd.uniform(24,29); g=geo[rosa]; R=np.array(Euler((0,math.radians(rnd.uniform(40,58)),-t_)).to_matrix())@np.array(Euler((rnd.uniform(-.5,.5),0,0)).to_matrix())
    M=np.eye(4); M[:3,:3]=R; M[:3,3]=[x*S,-y*S,(max(q_['P'][:,2].max() for q_ in unten)/S+6)*S]; t=neu(rosa,l,Matrix(M.tolist()),'angelehnt',True); rest=lauf(55); P=welt_p(t); a_,r_=polar(t['k'].matrix_world.translation); nb=beruehrt(t,P); neig=abs(math.degrees(math.asin(max(-1,min(1,float((np.array(t['k'].matrix_world.to_3x3().normalized())[2,0])))))))
    gut=min(len(nb),3)*2+(rest<1.5)*2+(20<neig<65)*3-abs(r_-40)*.15
    if best is None or gut>best[0]: best=(gut,l,t['k'].matrix_world.copy(),len(nb),rest,neig)
    weg_mit(t)
if best[3]>=1: neu(rosa,best[1],best[2],'angelehnt',False); print('angelehnt: Neigung',round(best[5]),'Grad, Nachbarn',best[3])
for i in rnd.sample([i for i in range(N) if i!=vorn],min(4,N-1)):
    a1=unten[i]['w']; b=((unten[(i+1)%N]['w']-a1)%360) or 40; t_=math.radians(a1+b/2); d=R0+rnd.uniform(20,24); x,y=d*math.cos(t_),d*math.sin(t_); art=rnd.choice(kern); l=rnd.uniform(9,14); R=haltung(art,0,rnd.uniform(0,360),x,y); M=np.eye(4); M[:3,:3]=R; M[:3,3]=[x*S,-y*S,(hoehe(x,y)+14)*S]
    t=neu(art,l,Matrix(M.tolist()),'klein',True); rest=lauf(40); P=welt_p(t)
    if rest>2 or not beruehrt(t,P) or polar(t['k'].matrix_world.translation)[1]>58: weg_mit(t); continue
    M=t['k'].matrix_world.copy(); weg_mit(t); neu(art,l,M,'klein',False)
print('gelegt',{r_:sum(t['rolle']==r_ for t in steine) for r_ in('unten','oben','angelehnt','klein')})
# ---------- Messen: echte Netze, nicht die Huellen ----------
def bvh(o,M): return BVHTree.FromPolygons([M@q.co for q in o.data.vertices],[p.vertices[:] for p in o.data.polygons])
B=bvh(bo,bo.matrix_world); T=[]
for t in steine: M=t['k'].matrix_world.copy(); t['o'].matrix_world=M; t['P']=np.array([M@q.co for q in t['o'].data.vertices]); T.append(bvh(t['o'],M))
def abstand(P,baum,kn=700):
    P=P[nr.choice(len(P),min(kn,len(P)),False)]; d=9.
    for p in P: q=baum.find_nearest(Vector(p),.08); d=min(d,q[3]) if q[0] is not None else d
    return d
erg=[]
for i,t in enumerate(steine):
    tief=min(((q[2]-(B.ray_cast(Vector((q[0],q[1],5)),Vector((0,0,-1)))[0] or Vector((0,0,-9)))[2]) for q in t['P'][nr.choice(len(t['P']),min(900,len(t['P'])),False)]),default=9)*100
    nb=[]
    for j in range(len(steine)):
        if j!=i and (steine[j]['k'].location-t['k'].location).length<.75: d=0. if T[i].overlap(T[j]) else min(abstand(t['P'],T[j]),abstand(steine[j]['P'],T[i])); nb.append((round(float(d)*1000,1),j)) if d<.012 else None
    v=t['k'].matrix_world.translation; erg.append(dict(nr=i,art=t['art'],rolle=t['rolle'],boden_cm=round(float(tief),2),nachbarn=[(d,j) for d,j in sorted(nb)],r_cm=round(float(math.hypot(v.x,v.y)*100),1)))
    e=erg[-1]; print(f"{i:2d} {e['rolle']:9s} {e['art'][:26]:26s} Boden {e['boden_cm']:6.2f} cm, r {e['r_cm']:5.1f}, beruehrt {[j for d,j in e['nachbarn'] if d<=3]}")
weg=[e['nr'] for e in erg if e['r_cm']>75 or e['r_cm']<18]; schweb=[e['nr'] for e in erg if e['nr'] not in weg and e['boden_cm']>.4 and not any(d<=3 for d,_ in e['nachbarn'])]; allein=[e['nr'] for e in erg if e['nr'] not in weg and sum(d<=3 for d,_ in e['nachbarn'])<2]
ring=[i for i in range(len(steine)) if i not in weg and steine[i]['rolle']!='klein']; Q=np.concatenate([steine[i]['P'] for i in ring]); wk=(np.degrees(np.arctan2(Q[:,1],Q[:,0]))%360).astype(int); offen=360-len(np.unique(wk))     # Grad ohne Stein, von der Mitte aus gesehen
getragen=sum(1 for e in erg if e['nr'] in ring and e['rolle']=='oben' and e['boden_cm']>4 and sum(d<=3 for d,_ in e['nachbarn'])>=2); rs=[e['r_cm'] for e in erg if e['rolle']=='unten' and e['nr'] not in weg]; ein=[e['nr'] for e in erg if e['nr'] in ring and sum(d<=3 for d,_ in e['nachbarn'])<2]
oben_h=float(max(t['P'][:,2].max() for i,t in enumerate(steine) if i not in weg)*100-hoehe(0,0)); punkte=100-2.5*offen-14*len(schweb)-7*len(ein)-9*len([w_ for w_ in weg if steine[w_]['rolle']!='klein'])+6*min(getragen,7)-1.5*max(0,oben_h-34)-1.2*max(0,(max(rs)-min(rs))-9)-2*abs(len(ring)-17)
print('ERGEBNIS',dict(punkte=round(float(punkte),1),offen_grad=int(offen),getragen=getragen,saat=SAAT,steine=len(steine),entfernt=weg,schwebend=schweb,weniger_als_zwei_nachbarn=allein,oberkante_cm=round(float(max(t['P'][:,2].max() for i,t in enumerate(steine) if i not in weg)*100-hoehe(0,0)),1)))
aus=[]
for i,t in enumerate(steine):                                  # Lage fuer Unreal: erst Netz in Hauptachsen, dann Simulation, dann zurueck gespiegelt
    if i in weg: t['o'].hide_render=True; continue
    g=geo[t['art']]; A=np.eye(4); A[:3,:3]=g['A'].T*t['s']; A[:3,3]=-(g['A'].T@g['c'])*t['s']; M=np.array(t['k'].matrix_world)@A; Y=np.diag([1,-1,1,1.]); U_=Y@M@Y; U_[:3,3]*=100; U_[:3,:3]*=100
    aus.append(dict(art=t['art'],rolle=t['rolle'],matrix=U_.tolist(),skala=t['s']*100,boden_cm=erg[i]['boden_cm']))
json.dump(dict(saat=SAAT,vorn=VORN,steine=aus,pruefung=erg),open(D+('probe.json' if PROBE else f'lage_{SAAT}.json'),'w'),indent=1)
# ---------- Pruefbild ----------
for t in steine: t['k'].hide_render=True; t['o'].data.polygons.foreach_set('use_smooth',[not PROBE]*len(t['o'].data.polygons))
def mat(n,c): m=bpy.data.materials.new(n); m.use_nodes=True; b_=next(k for k in m.node_tree.nodes if k.type=='BSDF_PRINCIPLED'); b_.inputs['Base Color'].default_value=(*c,1); b_.inputs['Roughness'].default_value=.9; return m
fa=dict(unten=mat('u',(.16,.14,.12)),oben=mat('o',(.09,.08,.08)),angelehnt=mat('r',(.62,.36,.30)),klein=mat('k',(.2,.18,.16))); bo.data.materials.append(mat('b',(.12,.13,.05)))
for t in steine: t['o'].data.materials.append(fa[t['rolle']])
if steine: steine[0]['o'].data.materials.clear(); steine[0]['o'].data.materials.append(mat('ocker',(.42,.27,.12)))
bpy.ops.object.light_add(type='SUN',rotation=(.7,.3,.5)); bpy.context.object.data.energy=3; bpy.context.object.data.angle=.2
sc.world=bpy.data.worlds.new('w'); sc.world.use_nodes=True; sc.world.node_tree.nodes['Background'].inputs[0].default_value=(.5,.6,.7,1); sc.world.node_tree.nodes['Background'].inputs[1].default_value=.7
t=math.radians(VORN); ziel=Vector((0,0,(hoehe(0,0)+10)*S)); ka=bpy.data.objects.new('Kam',bpy.data.cameras.new('Kam')); bpy.context.collection.objects.link(ka); sc.camera=ka; ka.data.lens=45
sc.render.engine='BLENDER_EEVEE' if 'BLENDER_EEVEE' in [e.identifier for e in bpy.types.RenderSettings.bl_rna.properties['engine'].enum_items] else 'CYCLES'; sc.render.resolution_x=1100; sc.render.resolution_y=720
for n,(e,h) in enumerate(((2.0,1.15),(1.0,2.3))): p=Vector((e*math.cos(t),-e*math.sin(t),ziel.z+h)); ka.location=p; ka.rotation_euler=(ziel-p).to_track_quat('-Z','Y').to_euler(); sc.render.filepath=D+(f'probe_{SAAT}' if PROBE else f'lage_{SAAT}')+f'_{n}.png'; bpy.ops.render.render(write_still=True)
