# Lässt Blender (Cycles) auf der Grafikkarte zeichnen, auch wenn das eigentliche Skript 'CPU' einträgt. Wird von rechnen.py --karte vor das Skript gesetzt; ohne OptiX bleibt alles beim Prozessor.
import bpy
def _an():
    try:
        p=bpy.context.preferences.addons['cycles'].preferences; p.compute_device_type='OPTIX'; p.get_devices(); n=0
        for d in p.devices: d.use=d.type=='OPTIX'; n+=d.use
        return n
    except Exception as e: print('KARTE: nicht verfügbar,',e); return 0
if _an():
    _alt=bpy.ops.render.render
    def _stelle(s,*_):
        if getattr(s,'cycles',None) and s.render.engine=='CYCLES' and s.cycles.device!='GPU': s.cycles.device='GPU'
    for h in ('render_init','render_pre'): getattr(bpy.app.handlers,h).append(bpy.app.handlers.persistent(_stelle))
    print('KARTE: Cycles zeichnet mit OptiX')
