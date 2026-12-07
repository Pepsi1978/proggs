# Erzeugt das eigene App-Symbol der DMZ-Karte (app.ico, 16–256 px) – Sechseck, Kartenraster, oranges Fadenkreuz.
# Aufruf: python tools/icon.py   → schreibt DmzKarte/app.ico (und web/icon.png für die Weboberfläche)
import math, os
from PIL import Image, ImageDraw, ImageFilter

S = 1024                       # Zeichnen in hoher Auflösung, dann sauber herunterrechnen
GOLD, ORANGE, DUNKEL, RASTER = (232, 178, 58), (255, 140, 0), (13, 19, 24), (255, 140, 0, 70)

def hexagon(cx, cy, r):
    return [(cx + r * math.cos(math.radians(60 * i - 90)), cy + r * math.sin(math.radians(60 * i - 90))) for i in range(6)]

def zeichne(n):
    img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # Grund: abgerundetes dunkles Quadrat mit leichtem Verlauf
    grund = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    gd = ImageDraw.Draw(grund)
    for y in range(S):
        t = y / S
        gd.line([(0, y), (S, y)], fill=(int(DUNKEL[0] + 18 * t), int(DUNKEL[1] + 26 * t), int(DUNKEL[2] + 30 * t), 255))
    maske = Image.new('L', (S, S), 0)
    ImageDraw.Draw(maske).rounded_rectangle([24, 24, S - 24, S - 24], radius=200, fill=255)
    img.paste(grund, (0, 0), maske)
    d = ImageDraw.Draw(img)
    cx = cy = S / 2
    r = 380
    hx = hexagon(cx, cy, r)
    # Raster im Sechseck (nur bei größeren Symbolen sichtbar)
    if n >= 48:
        raster = Image.new('RGBA', (S, S), (0, 0, 0, 0))
        rd = ImageDraw.Draw(raster)
        for i in range(-3, 4):
            rd.line([(cx + i * 110, 0), (cx + i * 110, S)], fill=RASTER, width=6)
            rd.line([(0, cy + i * 110), (S, cy + i * 110)], fill=RASTER, width=6)
        hm = Image.new('L', (S, S), 0)
        ImageDraw.Draw(hm).polygon(hx, fill=255)
        img.paste(raster, (0, 0), Image.composite(raster.split()[3], Image.new('L', (S, S), 0), hm))
    # Rote Gefahrenzone als Akzent (unten rechts im Sechseck)
    zone = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(zone).ellipse([cx + 40, cy + 60, cx + 250, cy + 250], fill=(255, 59, 48, 95), outline=(255, 59, 48, 230), width=14)
    img = Image.alpha_composite(img, zone)
    d = ImageDraw.Draw(img)
    # Goldenes Sechseck
    d.line(hx + hx[:2], fill=GOLD, width=58 if n >= 32 else 80, joint='curve')   # zwei Punkte doppelt: keine Kerbe an der Spitze
    # Oranges Fadenkreuz mit Leuchten
    glow = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    w = 46 if n >= 32 else 64
    gd.line([(cx, cy - 250), (cx, cy + 250)], fill=ORANGE + (255,), width=w)
    gd.line([(cx - 250, cy), (cx + 250, cy)], fill=ORANGE + (255,), width=w)
    gd.ellipse([cx - 70, cy - 70, cx + 70, cy + 70], outline=ORANGE + (255,), width=w)
    img = Image.alpha_composite(img, glow.filter(ImageFilter.GaussianBlur(22)))
    img = Image.alpha_composite(img, glow)
    d = ImageDraw.Draw(img)
    d.ellipse([cx - 22, cy - 22, cx + 22, cy + 22], fill=(255, 236, 200, 255))
    return img.resize((n, n), Image.LANCZOS)

wurzel = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
groessen = [16, 24, 32, 48, 64, 128, 256]
bilder = [zeichne(n) for n in groessen]
bilder[-1].save(os.path.join(wurzel, 'app.ico'), format='ICO', sizes=[(n, n) for n in groessen], append_images=bilder[:-1])
zeichne(192).save(os.path.join(wurzel, 'web', 'icon.png'))
print('app.ico und web/icon.png geschrieben')
