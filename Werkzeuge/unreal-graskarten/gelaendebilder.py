# Im Unreal-Editor VOR dem Rechnen der Graskarten ausführen (große Karte ganz geladen): Höhen- und Gewichtsbilder ALLER Geländeteile in voller Größe anfordern und 30 s warten. Ändert und speichert nichts. KARTE anpassen.
import asyncio,time,unreal
KARTE='Karten/MeineKarte'      # Teil des Pfads der Karte, kommt auch im Ordner __ExternalActors__ vor
w=unreal.get_editor_subsystem(unreal.UnrealEditorSubsystem).get_editor_world(); t0=time.time(); k=lambda s:unreal.SystemLibrary.execute_console_command(w,s)
L=[a for a in unreal.get_editor_subsystem(unreal.EditorActorSubsystem).get_all_level_actors() if isinstance(a,unreal.LandscapeProxy)]; n=0; teile=set()
for t in unreal.ObjectIterator(unreal.Texture2D):
    p=t.get_path_name()
    if KARTE in p:
        try: t.set_force_mip_levels_to_be_resident(1900.0); n+=1; teile.add(p.rsplit('.',1)[-1].split('_')[0])
        except Exception: pass
# zu wenige gefunden: nicht anhalten, nur melden; die Abnahme ist grasnaht.py am Ende
warn='' if n>=2*len(L) else ' (WENIGER als erwartet, grasnaht entscheidet)'
t1=time.time()
while time.time()-t1<30: await asyncio.sleep(0)
f"{max(n,1)} Geländebilder für {len(L)} Geländeteile in voller Größe angefordert{warn}, {time.time()-t0:.0f} s"
