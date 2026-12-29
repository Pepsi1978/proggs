"""Baut eine bash-Datei für die Vorprüfung um: Umleitungen (>, >>, <) über den Schatten, Python über die Sperre, Unreal-Aufrufe nur aufschreiben, davor der Vorspann kette_schein.sh. Verschachtelte Skripte laufen über dieselbe Funktion.
Aufruf: KETTE_ZU=<ziel> kette_umbau.py <skript> [Arbeitsordner]"""
import sys,os,re
HIER=os.path.dirname(os.path.abspath(__file__)).replace(os.sep,'/'); O=os.environ.get('SCHATTEN','').replace('\\','/').rstrip('/')
def wort(t,i):      # Ende eines Wortes ab i, mit Anführungszeichen, ${…} und $(…)
    n=len(t)
    while i<n:
        c=t[i]
        if c in ' \t\n;|&()<>': break
        if c=='\\': i+=2; continue
        if c=="'": i=t.find("'",i+1); i=n if i<0 else i+1; continue
        if c=='"':
            i+=1
            while i<n and t[i]!='"':
                if t[i]=='\\': i+=2
                elif t.startswith('$(',i): i=klammer(t,i+1)
                else: i+=1
            i+=1; continue
        if t.startswith('${',i): j=t.find('}',i); i=n if j<0 else j+1; continue
        if t.startswith('$(',i): i=klammer(t,i+1); continue
        i+=1
    return i
def klammer(t,i):      # i steht auf „(“
    z=0; n=len(t)
    while i<n:
        c=t[i]
        if c=='\\': i+=2; continue
        if c in '\'"': i=wort(t[:i]+t[i:],i) if 0 else _anf(t,i); continue
        z+=c=='('; z-=c==')'; i+=1
        if z==0: return i
    return n
def _anf(t,i):
    q=t[i]; i+=1
    while i<len(t) and t[i]!=q: i+=2 if q=='"' and t[i]=='\\' else 1
    return i+1
def umleiten(t):
    """> ziel  >> ziel  < quelle außerhalb von Anführungszeichen, Kommentaren, Heredocs und [[ ]] / (( )) umbiegen; Befehle in $(…) werden mitgenommen"""
    aus=[]; i=0; n=len(t); here=[]; stapel=[]      # stapel: '"' oder '('
    def anf(): return bool(stapel) and stapel[-1]=='"'
    while i<n:
        c=t[i]
        if anf():
            if c=='\\': aus.append(t[i:i+2]); i+=2; continue
            if c=='"': stapel.pop(); aus.append(c); i+=1; continue
            if t.startswith('$((',i): j=klammer(t,i+1); aus.append(t[i:j]); i=j; continue
            if t.startswith('$(',i): stapel.append('('); aus.append('$('); i+=2; continue
            aus.append(c); i+=1; continue
        if c=='\n':
            aus.append(c); i+=1
            for (z,tab) in here:      # Inhalt unverändert bis zur Endmarke
                while i<n:
                    j=t.find('\n',i); j=n if j<0 else j; l=t[i:j]; aus.append(t[i:j+1]); i=j+1
                    if (l.lstrip('\t') if tab else l).rstrip('\r')==z: break
            here=[]; continue
        if c=='\\': aus.append(t[i:i+2]); i+=2; continue
        if c=="'": j=_anf(t,i); aus.append(t[i:j]); i=j; continue
        if t.startswith("$'",i): j=_anf(t,i+1); aus.append(t[i:j]); i=j; continue
        if c=='"': stapel.append('"'); aus.append(c); i+=1; continue
        if c=='#' and (i==0 or t[i-1] in ' \t\n;&|('): j=t.find('\n',i); j=n if j<0 else j; aus.append(t[i:j]); i=j; continue
        if t.startswith('${',i): j=wort(t,i) if 0 else t.find('}',i)+1 or n; aus.append(t[i:j]); i=j; continue
        if t.startswith('$((',i): j=klammer(t,i+1); aus.append(t[i:j]); i=j; continue
        if t.startswith('((',i) and (i==0 or t[i-1] in ' \t\n;&|r'): j=klammer(t,i); aus.append(t[i:j]); i=j; continue
        if t.startswith('[[ ',i): j=t.find(' ]]',i); j=n if j<0 else j+3; aus.append(re.sub(r'(?<=\s)(-[efdsr])\s+("[^"]*"|\S+)',lambda m:f'{m[1]} "$(_L {m[2]})"',t[i:j])); i=j; continue
        if t.startswith('$(',i): stapel.append('('); aus.append('$('); i+=2; continue
        if c=='(': stapel.append('(') if 1 else 0; aus.append(c); i+=1; continue
        if c==')':
            if stapel and stapel[-1]=='(': stapel.pop()
            aus.append(c); i+=1; continue
        if t.startswith('<<<',i): aus.append('<<<'); i+=3; continue
        if t.startswith('<<',i):
            m=re.compile(r'<<(-?)\s*(["\']?)([\w.-]+)\2').match(t,i)
            if m: here.append((m[3],bool(m[1]))); aus.append(m[0]); i=m.end(); continue
        if t[i:i+2] in('<(','>('): aus.append(t[i]); i+=1; continue
        if c=='>':
            op='>>' if t.startswith('>>',i) else '>|' if t.startswith('>|',i) else '>'; j=i+len(op)
            if t.startswith('&',j): aus.append(op+'&'); i=j+1; continue
            while j<n and t[j] in ' \t': j+=1
            k=wort(t,j); w=t[j:k]
            if not w or w in('/dev/null','NUL','nul') or w.startswith('/dev/'): aus.append(t[i:k]); i=k; continue
            aus.append(f'{op}"$(_S {umleiten(w)}{" a" if op==">>" else ""})"'); i=k; continue
        if c=='<':
            if t.startswith('<&',i): aus.append('<&'); i+=2; continue
            j=i+1
            while j<n and t[j] in ' \t': j+=1
            k=wort(t,j); w=t[j:k]; aus.append(t[i:k] if not w or w.startswith('/dev/') else f'<"$(_L {umleiten(w)})"'); i=k; continue
        aus.append(c); i+=1
    return ''.join(aus)
BEF=r'(?m)(^|[;&|({`]|\bthen|\bdo|\belse|\|\||&&|!)(\s*)'
def _ohne_kommentare(t):
    return '\n'.join(re.sub(r'(^|[ \t])#.*$', '', z) for z in t.splitlines())


def pruefe_befehle(t):
    # Die Vorschau ist kein Sandkasten. Erlaubte umgeschriebene Werkzeuge wurden vorab ersetzt;
    # Kommentare lösen keinen Fehlalarm aus.
    aktiv = _ohne_kommentare(t)
    if re.search(r'(?i)[/\\][^/\\\r\n;|&]*?\.(?:bat|exe|cmd|com|ps1)\b', aktiv):
        raise ValueError('Vorprüfung angehalten: direkter Programmpfad')
    if re.search(r'(?i)\b(?:unrealeditor(?:-cmd)?|build\.bat|stop-process|kill|wmic|tskill|taskkill64|command|eval)\b', aktiv):
        raise ValueError('Vorprüfung angehalten: nicht simulierbarer Aufruf')
    protect=r'(?i)(?<![\w./\\-])(?:powershell|pwsh|cmd|taskkill)(?:\.exe)?\b'
    return re.sub(protect,lambda m:m[0].lower(),t)


def umbau(datei,cwd=None):
    p=datei if re.match(r'^[a-zA-Z]:|^/',datei) else os.path.join(cwd or os.getcwd(),datei); p=re.sub(r'^/([a-zA-Z])/',r'\1:/',p.replace('\\','/')); cw=re.sub(r'^/([a-zA-Z])/',r'\1:/',(cwd or '').replace('\\','/'))
    p=os.path.normpath(p if re.match(r'^[a-zA-Z]:',p) else cw+'/'+datei).replace(os.sep,'/'); p=p[0].upper()+p[1:]; s=O+'/'+p[0]+p[2:]
    t=open(s if O and os.path.isfile(s) else p,encoding='utf-8',errors='replace',newline='').read().replace('\r\n','\n'); sh='#!' if t.startswith('#!') else ''
    # Reguläre, vom Trockenlauf gekapselte Python- und Blender-Pfade vor der Pfadsperre umschreiben.
    t=re.sub(r'(?:[\w$/{}:.-]*/)?\.venv/Scripts/python(?:\.exe)?',lambda m:'$SPERRPY',t)
    t=re.sub(r'(?:"[^"\n]*blender\.exe"|\b[A-Za-z]:/\S*?blender\.exe\b)',lambda m:'blender_schein',t) if not re.search(r'=\s*"?[A-Za-z]:/\S*?blender\.exe',t) else re.sub(r'(=\s*"?)[A-Za-z]:/\S*?blender\.exe',lambda m:m[1]+'blender_schein',t)
    t=pruefe_befehle(t)
    t=umleiten(t)
    t=re.sub(r'(?:"\$0"|(?<![\\\w])\$0\b|"?\$\{?BASH_SOURCE(?:\[0\])?\}?"?)',lambda m:'"'+p+'"',t)      # „$0“ bleibt der echte Ort
    t=re.sub(r'(?<![\w./"$-])python3?(?:\.exe)?(?= +(?:-X|-u|-c|-B|- |[\w$"./]))','"$SPERRPY"',t)
    t=re.sub(BEF+r'(?:source|\.)\s+("[^"\n]+"|[^\s;&|]+)',lambda m:f'{m[1]}{m[2]}_q {m[3]}; builtin source "$_QUELLE"',t)
    t=re.sub(BEF+r'(?:exec\s+)?((?:"[^"\n]*\.sh"|[\w$/{}:.-]*\$?[\w$/{}:.-]+\.sh))(?=[\s;&|)]|$)',lambda m:f'{m[1]}{m[2]}bash {m[3]}' ,t)      # Skript ohne „bash“ davor
    t=re.sub(r'\bexec\s+bash\b','bash',t)
    return f'. "{HIER}/kette_schein.sh"\n'+t,p
if __name__=='__main__':
    t,_=umbau(sys.argv[1],sys.argv[2] if len(sys.argv)>2 else None); open(os.environ['KETTE_ZU'],'w',encoding='utf-8',newline='\n').write(t)
