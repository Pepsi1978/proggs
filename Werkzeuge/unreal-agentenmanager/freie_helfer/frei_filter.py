# frei_filter.py (Vorgabe [281], 31.12.2026): Was an kostenlose Modelle geht, enthält nie Schlüssel, Zugangsdaten, Links, Webadressen, Mailadressen, private Pfade oder Kennzeichen. pruefe(text) nennt die Art der Treffer, nie den Treffer selbst.
import re
MUSTER = {
    'Schlüssel': r'\b(?:sk|pk|rk|nvapi|ghp|gho|github_pat|xox[abp]|AIza|AKIA|hf|tvly|fc)[-_][A-Za-z0-9_-]{12,}|\bAIza[\w-]{20,}|\bAKIA[A-Z0-9]{12,}|-----BEGIN [A-Z ]*PRIVATE KEY',
    'Zugangsdaten': r'(?i)\b(?:api[_-]?key|passwor[dt]|passwd|secret|token|bearer|authorization)\b\s*[:=]\s*["\']?[^\s"\']{6,}',
    'Webadresse': r'(?i)\b(?:https?|ftp|wss?)://[^\s"\')]+|\bwww\.[a-z0-9-]+\.[a-z]{2,}',
    'Netzadresse': r'\b(?:10|172|192|127)\.\d{1,3}\.\d{1,3}\.\d{1,3}\b',
    'Mailadresse': r'[\w.+-]+@[\w-]+\.[a-z]{2,}',
    'privater Pfad': r'(?i)barwa|[/\\]SK[/\\]|Schwedenspiel|franks_aufnahmen',
    'Kennzeichen': r'\b[A-ZÄÖÜ]{1,3}-[A-Z]{1,2} ?\d{2,4}\b',
}
def pruefe(t): return [k for k, m in MUSTER.items() if re.search(m, t)]
if __name__ == '__main__':
    gut = ['const int32 N = Orte.Num(); Token = 3; // T584', 'float Secret() const;', 'K06_14 steht nach 0,66 s']; boese = ['key sk-or-v1-abcdefghijklmnop1234', 'siehe https://example.org/x', 'api_key="abcdef123456"', 'mail a.b@example.org', 'C:/Users/barwa/x', '192.168.1.5']
    assert all(not pruefe(x) for x in gut), [pruefe(x) for x in gut]; assert all(pruefe(x) for x in boese), [pruefe(x) for x in boese]; print('Filter in Ordnung')
