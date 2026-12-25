# Spieltest ohne Tastatur ueber den Unreal-MCP-Server (5.9.0, gelaufen am 25.12.2026). ue.py = schmale MCP-Huelle mit UE(zeit).tool(name), .py(code), .sende(...)
# Spieltest im Editor: spiel.py start | bild <datei> | lage | befehl "See.Teppich 1" | lauf <sek> <gier Grad oder x> [rennen] [hoch] [tief] | setz <x_m> <y_m> <gier> | spur | stop
import sys,json,base64,time; sys.path.insert(0,'.')
from ue import UE
ue=UE(50); A='EditorToolset.EditorAppToolset'; a=sys.argv[1:]
K='''w=unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).get_game_world()
p=unreal.GameplayStatics.get_player_pawn(w,0) if w else None
c=unreal.GameplayStatics.get_player_controller(w,0) if w else None
'''
LAGE=K+'''m=p.get_movement_component(); l=p.get_actor_location(); h=p.capsule_component.get_scaled_capsule_half_height()
str(dict(figur=p.get_class().get_name(),ort_m=[round(l.x/100,2),round(l.y/100,2)],fuss_cm=round(l.z-h,1),modus=str(m.movement_mode).split('.')[-1][:18],tempo=round(p.get_velocity().length()/100,2)))'''
def bild(datei):
    wl=[x for x in ue.tool('SceneCaptureToolset.SceneCaptureToolset.ListWorlds') if x['worldType']=='PIE'][0]['world']
    r=ue.sende('tools/call',{'name':'call_tool','arguments':{'toolset_name':'SceneCaptureToolset.SceneCaptureToolset','tool_name':'CaptureGameViewport','arguments':{'world':wl,'maxResolution':1600}}})
    for c in r['content']:
        if c['type']=='image': open(datei,'wb').write(base64.b64decode(c['data'])); print('Bild',datei)
        else: print(c['text'][:200])
b=a[0]
if b=='start': print(str(ue.tool(A+'.StartPIE'))[:300])
elif b=='stop': print(str(ue.tool(A+'.StopPIE'))[:200])
elif b=='bild': bild(a[1])
elif b=='lage': print(ue.py(LAGE))
elif b=='befehl': print(ue.py(K+f"unreal.SystemLibrary.execute_console_command(w,{a[1]!r},c); 'ok'"))
elif b=='setz': print(ue.py(K+f"c.set_control_rotation(unreal.Rotator(roll=0,pitch={float(a[4]) if len(a)>4 else -8},yaw={a[3]})); l=p.get_actor_location(); str(p.set_actor_location(unreal.Vector({a[1]}*100,{a[2]}*100,l.z+{float(a[5]) if len(a)>5 else 300}),False,True))"))
elif b=='lauf':        # Bewegungseingabe je Bild, unabhaengig vom Fenster im Vordergrund; schreibt eine Spur mit
    s=float(a[1]); g=a[2]; w=a[3:]
    print(ue.py(K+f'''import time,math
G={g!r}; unreal._spiel_spur=[]; E0=time.time()
if G!='x': c.set_control_rotation(unreal.Rotator(roll=0,pitch=-10,yaw=float(G)))
def z_(dt):
    try:
        j=time.time()-E0
        if j>{s}: unreal.unregister_slate_post_tick_callback(unreal._spiel_lauf); return
        y=math.radians(c.get_control_rotation().yaw); p.add_movement_input(unreal.Vector(math.cos(y),math.sin(y),0),1.0,False)
        l=p.get_actor_location(); h=p.capsule_component.get_scaled_capsule_half_height(); unreal._spiel_spur.append((round(j,2),round(l.x/100,2),round(l.y/100,2),round(l.z-h,1),round(p.get_velocity().length()/100,2),str(p.get_movement_component().movement_mode).split('.')[-1][:14]))
    except Exception as x: unreal.log_warning('lauf '+repr(x)[:200]); unreal.unregister_slate_post_tick_callback(unreal._spiel_lauf)
unreal._spiel_lauf=unreal.register_slate_post_tick_callback(z_)
'laeuft' '''))
elif b=='taste':       # loest eine Eingabeaktion aus wie ein Tastendruck: taste Ansicht | taste Hoch 0.3 | taste Rennen 5
    print(ue.py(K+f"""import time
N={a[1]!r}; D={float(a[2]) if len(a)>2 else .06}; q=[x for x in unreal.ObjectIterator(unreal.InputAction) if N.lower() in x.get_name().lower() and 'Default__' not in x.get_name()]
sub=unreal.SubsystemBlueprintLibrary.get_local_player_sub_system_from_player_controller(c,unreal.EnhancedInputLocalPlayerSubsystem); E0=time.time()
def t_(dt):
    try:
        if time.time()-E0>D: unreal.unregister_slate_post_tick_callback(unreal._spiel_taste); return
        sub.inject_input_vector_for_action(q[-1],unreal.Vector(1,0,0),[],[])
    except Exception as x: unreal.log_warning('taste '+repr(x)[:200]); unreal.unregister_slate_post_tick_callback(unreal._spiel_taste)
if q and sub: unreal._spiel_taste=unreal.register_slate_post_tick_callback(t_)
str([x.get_name() for x in q][:6])"""))
elif b=='spur': print(ue.py("import json\ns=getattr(unreal,'_spiel_spur',[]); n=max(1,len(s)//14); str([len(s)]+s[::n]+s[-1:])"))
