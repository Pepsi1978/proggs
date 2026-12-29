"""Optionaler Spieleingang für Projekte mit REC-Anzeige und FPost.
Die unveränderten Projektquellen bleiben beim lokalen Profil. Nur eindeutige Anker ersetzen.
"""
import re


def ergaenze(archiv,v):
    quelle,modul,klasse,cvar=(v[k] for k in ('anzeige_quelle','spielmodul','fahrzeugklasse','kennzeichen_cvar'))
    if (not re.fullmatch(r'\w+(?:/\w+)*',quelle) or not re.fullmatch(r'\w+',modul)
            or not re.fullmatch(r'\w+',klasse) or not re.fullmatch(r'\w+(?:\.\w+)*',cvar)):
        raise ValueError('Ungültiger Kennzeichenadapter')
    basis='Source/'+modul+'/'+quelle
    def tausch(s,alt,neu):
        if s.count(alt)!=1: raise ValueError('Anzeige passt nicht zum Adapter: '+alt[:48])
        return s.replace(alt,neu)
    ergebnis={}
    for endung in ('.h','.cpp'):
        n=basis+endung
        f=archiv/n
        if f.resolve()!=f.absolute(): raise ValueError('Umgeleitete Anzeigequelle')
        b=f.read_bytes()
        kodierung='utf-8-sig' if b.startswith(b'\xef\xbb\xbf') else 'utf-8'
        s=b.decode(kodierung).replace('\r\n','\n')
        if endung=='.h':
            s=tausch(s,'struct FPost {','struct FPost { FString Anfrage;')
            s=tausch(s,'float Takt =','FString Angefordert, Quittiert;\n\tint32 VorigeMarke = INDEX_NONE;\n\tfloat Takt =')
        else:
            s=tausch(s,'#include "HAL/FileManager.h"','#include "HAL/FileManager.h"\n#include "HAL/IConsoleManager.h"\n#include "HAL/PlatformProcess.h"')
            s=tausch(s,'FString V;\n\t\tif (IFileManager::Get().FileExists(PulsDatei))',
                     'FString V, GeleseneAnfrage;\n\t\tif (IFileManager::Get().FileExists(PulsDatei))')
            s=tausch(s,'bMikro = FCString::Atoi(*W[3]) != 0; }',"""bMikro = FCString::Atoi(*W[3]) != 0;
                if (W.Num() == 7 && W[4] == TEXT("@CVAR@ 0") && W[5].Len() == 32
                    && W[6] == FString::Printf(TEXT("%u"), FPlatformProcess::GetCurrentProcessId()))
                {
                    GeleseneAnfrage = W[5];
                }
            }""".replace('@CVAR@',cvar))
            s=tausch(s,'P->Laenge = Laenge;', 'P->Anfrage = GeleseneAnfrage; P->Laenge = Laenge;')
            s=tausch(s,'TArray<FString> Jetzt;', 'TArray<FString> Jetzt;\n\tFString Anfrage;')
            s=tausch(s,'Jetzt = MoveTemp(Post->Neu);','Anfrage = Post->Anfrage; Jetzt = MoveTemp(Post->Neu);')
            alt='if (bRec != '+klasse+'::bAufnahme)'
            i=s.index(alt)
            j=s.index('\n\tfor (const FString& T : Jetzt)',i)
            if 'video_kennzeichen.txt' not in s[i:j] or klasse+'::Aufnahme(bRec);' not in s[i:j]:
                raise ValueError('Aufnahmelogik geändert')
            # Kein Konsolenbefehl aus der Datei. Ausschließlich die konfigurierte Variable und Wert 0.
            block="""if (bRec && !Anfrage.IsEmpty() && Anfrage != Quittiert)
    {
        if (IConsoleVariable* Marke = IConsoleManager::Get().FindConsoleVariable(TEXT("@CVAR@")))
        {
            if (Angefordert != Anfrage)
            {
                if (VorigeMarke == INDEX_NONE) { VorigeMarke = Marke->GetInt(); }
                Marke->Set(0, ECVF_SetByConsole);
                Angefordert = Anfrage;
            }
            else if (@AUTO@::bAufnahme && Marke->GetInt() == 0)
            {
                // Erst im folgenden Spieltakt bestätigen, nachdem die Fahrzeuggestalt gewechselt hat.
                const FString Beleg = FString::Printf(TEXT("%s;0;%u"), *Anfrage, FPlatformProcess::GetCurrentProcessId());
                if (FFileHelper::SaveStringToFile(Beleg, TEXT("@Z@/video_kennzeichen.txt"), FFileHelper::EEncodingOptions::ForceUTF8WithoutBOM))
                {
                    Quittiert = Anfrage;
                }
            }
        }
    }
    if (!bRec && VorigeMarke != INDEX_NONE)
    {
        if (IConsoleVariable* Marke = IConsoleManager::Get().FindConsoleVariable(TEXT("@CVAR@")))
        {
            if (Marke->GetInt() == 0) { Marke->Set(VorigeMarke, ECVF_SetByConsole); }
        }
        VorigeMarke = INDEX_NONE;
        Angefordert.Reset();
        Quittiert.Reset();
    }
    if (bRec != @AUTO@::bAufnahme) { @AUTO@::Aufnahme(bRec); }"""
            s=s[:i]+block.replace('@AUTO@',klasse).replace('@CVAR@',cvar).replace('@Z@',v['wurzel']+'/Zwischenspeicher')+s[j:]
            s=tausch(s,'Super::Deinitialize();',"""if (VorigeMarke != INDEX_NONE)
    {
        if (IConsoleVariable* Marke = IConsoleManager::Get().FindConsoleVariable(TEXT("@CVAR@")))
        {
            if (Marke->GetInt() == 0) { Marke->Set(VorigeMarke, ECVF_SetByConsole); }
        }
        VorigeMarke = INDEX_NONE;
        Angefordert.Reset();
        Quittiert.Reset();
    }
    if (@AUTO@::bAufnahme) { @AUTO@::Aufnahme(false); }
    Super::Deinitialize();""".replace('@AUTO@',klasse).replace('@CVAR@',cvar))
        if b'\r\n' in b: s=s.replace('\n','\r\n')
        ergebnis['P/'+n]=s.encode(kodierung)
    return ergebnis
