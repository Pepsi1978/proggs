# Gebaut und angesehen am 25.12.2026 in Unreal 5.9.0. Nutzt die Wellenfunktion des Oberflaechenmaterials (13_wasser.py, struct Nz, see10) und eine Parameter Collection mit WellenWind, WellenRicht, SZ (Sinus Sonnenhoehe), Deckung
# Unterwasserbild: Wellenunterseite mit Himmelsfenster (Snellius) und Nachbearbeitung (Truebung, Kaustik, Lichtstrahlen, Schwebteilchen, Wasserlinie). Herleitung: naturwelt-unterwasser-schwimmen-boot-fische.md
# Braucht keine Spiellogik: beide Materialien rechnen die Wellenhoehe an der Kamera selbst, mit derselben Formel wie M_Wasser (Wind und Richtung aus MPC_Wetter)
import math
ml=unreal.MaterialEditingLibrary; at=unreal.AssetToolsHelpers.get_asset_tools(); al=unreal.EditorAssetLibrary; ea=unreal.get_editor_subsystem(unreal.EditorActorSubsystem)
P='/Game/Welt/Material'; MP=unreal.MaterialProperty; OT=unreal.CustomMaterialOutputType; mpc=unreal.load_asset(P+'/MPC_Wetter')
li=list(mpc.get_editor_property('scalar_parameters')); da={str(q.get_editor_property('parameter_name')) for q in li}
if 'WellenWind' not in da:
    for n,v in(('WellenWind',3.0),('WellenRicht',.6)): q=unreal.CollectionScalarParameter(); q.set_editor_property('parameter_name',n); q.set_editor_property('default_value',v); li.append(q)
    mpc.set_editor_property('scalar_parameters',li); al.save_loaded_asset(mpc)
def neu(name):
    z=f'{P}/{name}'
    if al.does_asset_exist(z): m=unreal.load_asset(z); ml.delete_all_material_expressions(m); return m
    return at.create_asset(name,P,unreal.Material,unreal.MaterialFactoryNew())
def E(m,k,x,y): return ml.create_material_expression(m,k,x,y)
def sk(m,n,v,y): e=E(m,unreal.MaterialExpressionScalarParameter,-1300,y); e.set_editor_property('parameter_name',n); e.set_editor_property('default_value',v); return e
def ve(m,n,v,y): e=E(m,unreal.MaterialExpressionVectorParameter,-1300,y); e.set_editor_property('parameter_name',n); e.set_editor_property('default_value',unreal.LinearColor(*v)); return e
def cp(m,n,y): e=E(m,unreal.MaterialExpressionCollectionParameter,-1300,y); e.set_editor_property('collection',mpc); e.set_editor_property('parameter_name',n); return e
def tx(m,n,art,y): e=E(m,unreal.MaterialExpressionTextureObjectParameter,-1300,y); e.set_editor_property('parameter_name',n); e.set_editor_property('texture',unreal.load_asset(P+'/'+n)); e.set_editor_property('sampler_type',art); return e
def hl(m,code,ein,typ,x,y,mehr=()):
    e=E(m,unreal.MaterialExpressionCustom,x,y); e.set_editor_property('code',code); e.set_editor_property('output_type',typ); l=[]; zu=[]
    for q in ein: i=unreal.CustomInput(); i.set_editor_property('input_name',q[0]); l.append(i)
    for n_,t_ in mehr: o=unreal.CustomOutput(); o.set_editor_property('output_name',n_); o.set_editor_property('output_type',t_); zu.append(o)
    if zu: e.set_editor_property('additional_outputs',zu)
    e.set_editor_property('inputs',l)
    for q in ein:
        if not ml.connect_material_expressions(q[1],q[2] if len(q)>2 else '',e,q[0]): raise Exception('Eingang '+q[0])
    return e
src=open('PROJEKT/13_wasser.py',encoding='utf-8').read(); W0=src.split("WELLEN=r'''")[1].split("'''")[0] if "WELLEN=r'''" in src else src.split("WELLEN='''")[1].split("'''")[0]
NZ=W0[W0.index('struct Nz{'):W0.index('float3 zu=K-W;')]; KR=W0[W0.index('float3 zu=K-W;'):W0.index('[branch] if(RG>.001)')]
alt='float tief=max(SD-PD,0)/max(PD,1)*max(K.z-W.z,0);'
if alt not in KR: raise Exception('Wellencode in 13_wasser.py hat sich geaendert')
KR=KR.replace(alt,'float tief=100;')
LICHT='''
float sz=saturate(SZ), klar=pow(saturate(1-Deckung*.97),1.4);
float Himmel=lerp(3000+15000*sz,500+27000*sz,Deckung)*smoothstep(-.02,.06,SZ)+420*exp(min(SZ,0)*32);     // Himmelslicht in Lux: klar, bedeckt, Daemmerung
float3 Es=ResolvedView.DirectionalLightColor.rgb*PI*saturate(sz*4)*klar;
'''
# ---------- Unterseite: Netz mit umgekehrtem Umlaufsinn ----------
NW=192; F=2*math.pi/NW; NR=int(math.log(4000/.35)/F)+2; z='/Game/Welt/Netze/SM_Wellennetz_unten'
nt=int(unreal.load_asset(z).get_num_triangles(0)) if al.does_asset_exist(z) else 0
if nt!=1 and nt<50000:
    sm=unreal.load_asset(z) if al.does_asset_exist(z) else al.duplicate_asset('/Engine/BasicShapes/Plane',z)
    d=unreal.StaticMesh.create_static_mesh_description(); pg=d.create_polygon_group(); vi=[]
    def punkt(x,y): i=d.create_vertex(); d.set_vertex_position(i,unreal.Vector(x,y,0)); a=d.create_vertex_instance(i); d.set_vertex_instance_uv(a,unreal.Vector2D(x*.001,y*.001),0); return a
    mitte=punkt(0,0)
    for r in range(NR):
        q=35*math.exp(r*F); vi.append([punkt(q*math.cos((k+.5*(r%2))*F),q*math.sin((k+.5*(r%2))*F)) for k in range(NW)])
        if r%20==0: await asyncio.sleep(0)
    for k in range(NW): d.create_triangle(pg,[mitte,vi[0][k],vi[0][(k+1)%NW]])
    for r in range(NR-1):
        a,b=vi[r],vi[r+1]
        for k in range(NW):
            l=(k+1)%NW
            if r%2==0: d.create_triangle(pg,[a[k],b[k],a[l]]); d.create_triangle(pg,[a[l],b[k],b[l]])
            else: d.create_triangle(pg,[a[k],b[k],b[l]]); d.create_triangle(pg,[a[k],b[l],a[l]])
        if r%20==0: await asyncio.sleep(0)
    sm.build_from_static_mesh_descriptions([d],False,False); es=unreal.get_editor_subsystem(unreal.StaticMeshEditorSubsystem); b=es.get_lod_build_settings(sm,0); b.set_editor_property('recompute_normals',True); b.set_editor_property('recompute_tangents',True); es.set_lod_build_settings(sm,0,b)
    for k in('positive_bounds_extension','negative_bounds_extension'): sm.set_editor_property(k,unreal.Vector(400000,400000,2000))
    al.save_loaded_asset(sm)
sm=unreal.load_asset(z); await asyncio.sleep(0)
m=neu('M_Wasser_Unten'); m.set_editor_property('shading_model',unreal.MaterialShadingModel.MSM_UNLIT)
wp=E(m,unreal.MaterialExpressionWorldPosition,-1300,0); ka=E(m,unreal.MaterialExpressionCameraPositionWS,-1300,80); ti=E(m,unreal.MaterialExpressionTime,-1300,160)
wi=cp(m,'WellenWind',240); wr=cp(m,'WellenRicht',320); dk=cp(m,'Deckung',400); szp=cp(m,'SZ',480); smk=tx(m,'T_seemaske',unreal.MaterialSamplerType.SAMPLERTYPE_LINEAR_COLOR,560); kt=tx(m,'T_waldkante',unreal.MaterialSamplerType.SAMPLERTYPE_LINEAR_GRAYSCALE,640)
pw=sk(m,'PixelWinkel',.0007,720); ext=ve(m,'Absorption',(0.0061,0.0080,0.0160,0),800); stp=ve(m,'Streuung',(0.000115,0.000121,0.000098,0),900)
opt=hl(m,NZ+KR+'''
float3 N=normalize(float3(-sl,1)), I=-V; float ci=saturate(dot(I,N)), k_=1-1.777*(1-ci*ci); FR=1; float3 Tb=float3(0,0,1);
if(k_>0){ float ct=sqrt(k_); Tb=normalize(1.333*I-(1.333*ci-ct)*N); float rs=(1.333*ci-ct)/(1.333*ci+ct), rp=(ci-1.333*ct)/(ci+1.333*ct); FR=.5*(rs*rs+rp*rp); }
float lt=max(length(Tb.xy),.02), s_=max(Tb.z,.004)/lt; float2 d_=Tb.xy/lt; Wald=0; float t_=12;                    // Waldkante im Himmelsfenster
for(int i=0;i<20;i++){ float2 q_=(p+d_*t_-float2(-6047,-4462))/float2(9182,13262); float h_=KT.SampleLevel(Material.Clamp_WorldGroupSettings,q_,0).r*100; Wald=max(Wald,smoothstep(-1-t_*.012,1+t_*.012,h_-s_*t_)*smoothstep(2,8,h_)); t_*=1.3; }
Rz=I.z-2*ci*N.z; Tb.z=max(Tb.z,.01); return normalize(Tb);''',
 [('W',wp),('T',ti),('K',ka),('Wind',wi),('WR',wr),('PW',pw),('SM',smk),('KT',kt)],OT.CMOT_FLOAT3,-800,0,[('FR',OT.CMOT_FLOAT1),('Wald',OT.CMOT_FLOAT1),('Rz',OT.CMOT_FLOAT1)])
env=E(m,unreal.MaterialExpressionSkyLightEnvMapSample,-450,0); rr=E(m,unreal.MaterialExpressionConstant,-650,160); rr.set_editor_property('r',.08)
ein_=[str(x) for x in ml.get_material_expression_input_names(env)]
if len(ein_)<2: ein_=['Direction','Roughness']
for i,q in((0,opt),(1,rr)):
    if not ml.connect_material_expressions(q,'',env,ein_[i]): raise Exception('Himmelsprobe '+str(ein_))
aus=hl(m,LICHT+'''float3 luft=Env*lerp(1,float3(.055,.075,.035),Wald);
float sn=saturate(dot(Ta,ResolvedView.DirectionalLightDirection)); luft+=Es*(1-Wald)*(pow(sn,900)*140+pow(sn,60)*1.2);          // Sonne im bewegten Fenster
float3 ex=max(Ab+St,1e-5); float3 spiegel=(St/ex)/(4*PI)*(Es*.7+Himmel)*1.05/(1-min(Rz,0));
return lerp(luft,spiegel,saturate(FR));''',[('Env',env),('Ta',opt),('FR',opt,'FR'),('Wald',opt,'Wald'),('Rz',opt,'Rz'),('SZ',szp),('Deckung',dk),('Ab',ext),('St',stp)],OT.CMOT_FLOAT3,-200,0)
lp=E(m,unreal.MaterialExpressionWorldPosition,-1300,1150); lp.set_editor_property('world_position_shader_offset',unreal.WorldPositionIncludedOffsets.WPT_EXCLUDE_ALL_SHADER_OFFSETS)
netz=hl(m,NZ+'''if(K.z>260) return float3(0,0,-60000)-LP;          // Kamera ueber Wasser: alles in einen Punkt, kostet nichts
float2 p=(K.xy+LP.xy)*.01; float zelle=.0327*length(LP.xy)*.01+.02; float3 D; float2 S; float J,HS,SJ;
float2 ms=SM.SampleLevel(Material.Clamp_WorldGroupSettings,(p-float2(-6047,-4462))/float2(9182,13262),0).rg; n.see10(p,T,Wind,WR,zelle,D,S,J,HS,SJ);
return float3(p*100+D.xy*100,ms.r<.5?-60000.0:D.z*100-.6)-LP;''',[('LP',lp),('K',ka),('T',ti),('Wind',wi),('WR',wr),('SM',smk)],OT.CMOT_FLOAT3,-700,1150)
for q,p_ in((aus,MP.MP_EMISSIVE_COLOR),(netz,MP.MP_WORLD_POSITION_OFFSET)):
    if not ml.connect_material_property(q,'',p_): raise Exception('Ausgang '+str(p_))
ml.recompile_material(m); al.save_loaded_asset(m); await asyncio.sleep(0)
u1=ml.get_statistics(m).get_editor_property('num_pixel_shader_instructions')
for a in ea.get_all_level_actors():
    if a.get_actor_label()=='WasserUnten': ea.destroy_actor(a)
a=ea.spawn_actor_from_class(unreal.StaticMeshActor,unreal.Vector(0,0,0)); a.set_actor_label('WasserUnten'); a.set_folder_path('See'); k=a.static_mesh_component; k.set_editor_property('static_mesh',sm); k.set_material(0,m); k.set_collision_enabled(unreal.CollisionEnabled.NO_COLLISION)
for q in('cast_shadow','affect_dynamic_indirect_lighting','affect_distance_field_lighting','visible_in_ray_tracing'): k.set_editor_property(q,False)

# ---------- Nachbearbeitung ----------
U=r"""struct U{
 uint3 h(int3 c){uint3 v=uint3(c+1048576)*1664525u+1013904223u; v.x+=v.y*v.z; v.y+=v.z*v.x; v.z+=v.x*v.y; v^=v>>16u; v.x+=v.y*v.z; v.y+=v.z*v.x; v.z+=v.x*v.y; return v;}
 float3 r(int3 c){return float3(h(c)>>8u)/16777216.0;}
 float w(float2 p){int2 i=int2(floor(p)); float2 f=frac(p); f=f*f*(3-2*f); return lerp(lerp(r(int3(i,0)).x,r(int3(i+int2(1,0),0)).x,f.x),lerp(r(int3(i+int2(0,1),0)).x,r(int3(i+int2(1,1),0)).x,f.x),f.y);}
 float zelle(float2 p,float t){int2 i=int2(floor(p)); float2 f=frac(p); float a=8,b=8;
  for(int y=-1;y<=1;y++) for(int x=-1;x<=1;x++){ float3 z=r(int3(i+int2(x,y),7)); float2 q=float2(x,y)+.5+.38*sin(t*(.7+z.z)+6.2831853*z.xy)-f; float d=dot(q,q); if(d<a){b=a;a=d;} else if(d<b){b=d;} }
  return 1-saturate((sqrt(b)-sqrt(a))*2.2);}
 float kau(float2 x,float t){float2 v=float2(w(x/37+t*.21),w(x/37+19.3-t*.17))-.5; float a=zelle(x/23+v*.9,t*1.7), b=zelle(x/41-v*.7+5.2,t*1.1); return a*a*a*a*.65+b*b*b*b*.5-.233;}
} u;
"""
PP=r"""
float3 szene=Farbe.rgb, bild=szene, Ks=Kam; [branch] if(Ks.z<260){
float3 ray=-normalize(CV); float vor=max(dot(ray,ResolvedView.ViewForward),1e-3);
float2 pk=Ks.xy*.01; float see=step(.5,SM.SampleLevel(Material.Clamp_WorldGroupSettings,(pk-float2(-6047,-4462))/float2(9182,13262),0).r);
float3 D=0; float2 S=0; float J,HS,SJ; n.see10(pk,Zeit,Wind,WR,.02,D,S,J,HS,SJ); n.see10(pk-D.xy,Zeit,Wind,WR,.02,D,S,J,HS,SJ);     // Wellenhoehe genau ueber der Kamera
float Hw=D.z*100; float3 Pn=Ks+ray*(ResolvedView.NearPlane/vor);
float hw=Hw+dot(S,(Pn-Ks).xy)+(u.w(Pn.xy/7+Zeit*1.1)-.5)*.7, ab=hw-Pn.z, nass=see*saturate(ab/.12+.5);
[branch] if(nass>0){
 """+LICHT+r"""
 float3 ext=max((Ab+St)*Truebung,1e-5), S0=(St*Truebung/ext)/(4*PI)*Mehrfach; float d=min(Tiefe.r/vor,1e5);
 float3 Pp=Ks+ray*d; float zp=max(Hw-Pp.z,0), h0=max(Hw-Ks.z,0); float2 sh=ResolvedView.DirectionalLightDirection.xy/1.333; float3 s=float3(sh,sqrt(max(1-dot(sh,sh),.05)));
 float3 C=szene;
 [branch] if(zp>2 && d<1200 && klar>.05){ float weich=smoothstep(3,25,zp)*exp(-zp/150)*saturate(Normale.z*1.3)*(1-smoothstep(600,1200,d))*klar*saturate(sz*4); C*=max(1+Kaustik*3*weich*u.kau(Pp.xy+s.xy/s.z*zp,Zeit),.25); }
 float mw=max(1-ray.z,.12), cs=dot(ray,s), hg=.64/pow(1.36-1.2*cs,1.5);
 float3 L=S0*(Es*(.6+.4*hg)+Himmel)*exp(-ext*h0)*(1-exp(-ext*mw*d))/mw;
 [branch] if(klar>.08){                                                                       // Lichtstrahlen, nur bei Sonne
  float dt=min(d,500)/16, jit=u.r(int3(int2(Parameters.SvPosition.xy),int(View.StateFrameIndexMod8))).x, summe=0;
  for(int k=0;k<16;k++){ float t=(k+jit)*dt; float3 p=Ks+ray*t; float tz=max(Hw-p.z,0); float2 q=p.xy+s.xy/s.z*tz; float a=u.w(q/31+Zeit*float2(.35,.2)), b=u.w(q/53-Zeit*float2(.2,.31)+7.1), v=saturate(1-abs(a-b)*2.5); v*=v; summe+=(v*v-.193)*exp(-ext.g*(t+tz))*dt; }
  L=max(L+Strahlen*S0*Es*hg*ext*summe,0); }
 float3 drift=float3(6*sin(Zeit*.11),6*cos(Zeit*.07),Zeit*.35), o=(Ks+drift)/12; int3 c=int3(floor(o)), st=int3(lerp(-1.0,1.0,step(0,ray)));     // Schwebteilchen in 12-cm-Zellen
 float3 td=1/max(abs(ray),1e-4), tm=lerp(o-floor(o),floor(o)+1-o,step(0,ray))*td; float teil=0;
 for(int k=0;k<20;k++){
  if(u.r(c).x<.22){ float3 pp=(float3(c)+.2+.6*u.r(c+int3(91,17,53)))*12-drift-Ks; float t=dot(pp,ray); if(t>8 && t<d) teil+=saturate(1-length(pp-ray*t)/(.05+.06*u.r(c).y+t*.0007))*exp(-ext.g*t); }
  if(tm.x<tm.y && tm.x<tm.z){c.x+=st.x; tm.x+=td.x;} else if(tm.y<tm.z){c.y+=st.y; tm.y+=td.y;} else {c.z+=st.z; tm.z+=td.z;} }
 L+=Teilchen*teil*S0*(Es*hg+Himmel)*exp(-ext*h0);
 float3 uw=(C*exp(-ext*(d+zp))+L)*min(exp(ext.g*h0*Anpassung),3); bild=lerp(szene,uw,nass); }
float ra=ab/.22; bild*=1-.45*see*exp(-ra*ra); }                                              // dunkler Saum an der Wasserlinie
return bild;
"""
m=neu('M_Unterwasser'); m.set_editor_property('material_domain',unreal.MaterialDomain.MD_POST_PROCESS); m.set_editor_property('blendable_location',unreal.BlendableLocation.BL_SCENE_COLOR_BEFORE_DOF)
def st(i,y): e=E(m,unreal.MaterialExpressionSceneTexture,-1300,y); e.set_editor_property('scene_texture_id',i); return e
f_,t_,n_=st(unreal.SceneTextureId.PPI_POST_PROCESS_INPUT0,0),st(unreal.SceneTextureId.PPI_SCENE_DEPTH,120),st(unreal.SceneTextureId.PPI_WORLD_NORMAL,240)
x=hl(m,U+NZ+PP,[('Farbe',f_,'Color'),('Tiefe',t_,'Color'),('Normale',n_,'Color'),('CV',E(m,unreal.MaterialExpressionCameraVectorWS,-1300,360)),('Kam',E(m,unreal.MaterialExpressionCameraPositionWS,-1300,440)),('Zeit',E(m,unreal.MaterialExpressionTime,-1300,520)),
 ('Wind',cp(m,'WellenWind',600)),('WR',cp(m,'WellenRicht',680)),('SZ',cp(m,'SZ',760)),('Deckung',cp(m,'Deckung',840)),('SM',tx(m,'T_seemaske',unreal.MaterialSamplerType.SAMPLERTYPE_LINEAR_COLOR,920)),
 ('Ab',ve(m,'Absorption',(0.0061,0.0080,0.0160,0),1000)),('St',ve(m,'Streuung',(0.000115,0.000121,0.000098,0),1100)),('Truebung',sk(m,'Truebung',1.5,1200)),('Mehrfach',sk(m,'Mehrfach',1.05,1280)),('Kaustik',sk(m,'Kaustik',.35,1360)),('Strahlen',sk(m,'Strahlen',.6,1440)),('Teilchen',sk(m,'Teilchen',.5,1520)),('Anpassung',sk(m,'Anpassung',.45,1600))],OT.CMOT_FLOAT3,-500,0)
if not ml.connect_material_property(x,'',MP.MP_EMISSIVE_COLOR): raise Exception('Ausgang Bild')
ml.recompile_material(m); al.save_loaded_asset(m); u2=ml.get_statistics(m).get_editor_property('num_pixel_shader_instructions')
b=next(a for a in ea.get_all_level_actors() if a.get_actor_label()=='Bildstimmung'); b.modify(True); b.add_or_update_blendable(m,1.0)
if not u1 or not u2: raise Exception(f'uebersetzt nicht: Unterseite {u1}, Bild {u2}')
f'Unterwasser gebaut: Unterseite {u1}, Bild {u2} Anweisungen, Netz {sm.get_num_triangles(0)} Dreiecke'
