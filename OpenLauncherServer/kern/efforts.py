"""Effort-Stufen je Modell für die Server-Konsole: dieselbe Tabelle wie Jarvis/.../faehigkeit/OpenLauncherEfforts.kt (Vorlage: OpenCodeVariantCatalog.GetLauncherLevels).

Ändert sich die Tabelle dort, muss sie hier mit. Einzige Abweichung vom PC: Claude Opus 5.6 kennt Windows nur aus seinem gemerkten Stand.
"""
from __future__ import annotations

BREIT = ["low", "medium", "high"]
GPT52 = ["none", "low", "medium", "high", "xhigh"]
AKTUELL = ["low", "medium", "high", "xhigh", "max", "ultra"]
LUNA = ["low", "medium", "high", "xhigh", "max"]
SOL_FAMILIE = {"gpt-6.3-astra", "gpt-6.2-sol", "gpt-6-astra", "gpt-6.1-sol", "gpt-6.1-terra", "gpt-5.6-terra"}
KIMI = {"k3.1-pro", "k3.1-pro-highspeed", "k3.2-flash", "k3", "k3-256k", "kimi-for-coding"}
ANTHROPIC_FUENF = {"claude-opus-5-6", "claude-opus-5", "claude-fable-5-1", "claude-fable-5", "claude-opus-4-8", "claude-opus-4-7", "claude-sonnet-5-6", "claude-sonnet-5",
                   "claude-haiku-5-5", "claude-haiku-4-5"}
# Stand 30.12.2026, aus den reasoning_options von models.dev.
ZEN = {
    "deepseek-v4.1-flash-free": ["low", "high", "max"],
    "hy4-flash-free": ["none", "high"],
    "muse-ember-1.1-free": ["minimal", "low", "medium", "high", "xhigh", "max"],
    "nemotron-3.5-super-vl-free": ["none", "minimal", "low", "medium", "high", "xhigh"],
}
NVIDIA = {
    "z-ai/glm-5.3-flash": ["low", "high", "max"],
    "thinkingmachines/inkling-2-mini": ["minimal", "low", "medium", "high", "xhigh", "max"],
    "thinkingmachines/inkling-2-small": ["none", "minimal", "low", "medium", "high", "xhigh", "max"],
    "moonshotai/kimi-k3.1-pro": ["low", "high", "max"],
    "poolside/laguna-xs-2.1": ["none", "thinking"],
    "minimaxai/minimax-m3.1-flash": ["low", "medium", "high", "xhigh", "max"],
    "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning": ["none", "thinking"],
    "nvidia/nemotron-3-ultra-550b-a55b": ["none", "medium", "high"],
    "nvidia/nemotron-3.5-bolt-e4b": ["none", "thinking"],
    "nvidia/nemotron-3.5-lightning-30b-a3b": ["none", "thinking"],
    "nvidia/nemotron-3.5-super-vl-120b-a12b": ["none", "low", "high"],
    "qwen/qwen4-35b-a3b": ["none", "thinking"],
    "stepfun-ai/step-5-preview": ["none", "minimal", "low", "medium", "high", "xhigh", "max"],
}


def immer_fest(anbieter: str, slug: str) -> bool:
    """Die aktuellen OpenAI-Modelle zeigt OpenLauncher immer aus der festen Tabelle, nie aus einem gemerkten Stand."""
    return anbieter.lower() == "openai" and (slug in SOL_FAMILIE or slug == "gpt-6-luna")


def _anthropic(roh: str) -> list:
    s = roh.removesuffix("[1m]")
    if s in ANTHROPIC_FUENF:
        return ["low", "medium", "high", "xhigh", "max"]
    if s in ("claude-opus-4-6", "claude-sonnet-4-6"):
        return ["low", "medium", "high", "max"]
    return BREIT if s == "claude-opus-4-5" else []


def _gpt(s: str, codex_sonst: list) -> list | None:
    """Die gemeinsamen GPT-Regeln von direktem OpenAI und OpenRouter; None: Der Aufrufer entscheidet über den Rest."""
    if s in SOL_FAMILIE:
        return AKTUELL
    if s == "gpt-6-luna":
        return LUNA
    if "-chat" in s:
        return ["medium"]
    if "pro" in s:
        return ["medium", "high", "xhigh"] if "gpt-5." in s else ["high"]
    if "codex" in s:
        return GPT52 if any(v in s for v in ("gpt-5.3", "gpt-5.4", "gpt-5.5")) else codex_sonst
    if s.startswith("gpt-6"):
        return GPT52
    if s.startswith("gpt-5.1"):
        return ["none", "low", "medium", "high"]
    return GPT52 if s.startswith("gpt-5.") else None


def _openai(s: str) -> list:
    if s not in SOL_FAMILIE and s != "gpt-6-luna" and ("-mini" in s or "-nano" in s):
        return []
    stufe = _gpt(s, BREIT)
    if stufe is not None:
        return stufe
    return ["minimal", "low", "medium", "high"] if s.startswith("gpt-5") else []


def _zen(s: str) -> list:
    return list(ZEN.get(s, []))


def _nvidia(s: str) -> list:
    return list(NVIDIA.get(s, []))


def _glm52(s: str) -> bool:
    return "glm-5.2" in s or "glm-5-2" in s or "glm-5p2" in s


def _openai_kompatibel(kennung: str) -> list:
    stufe = _gpt(kennung.removeprefix("openai/"), ["low", "medium", "high", "xhigh"])
    return stufe if stufe is not None else ["none", "minimal", "low", "medium", "high", "xhigh"]


def _openrouter(s: str) -> list:
    bekannt = _glm52(s) or s.startswith(("openai/gpt-6", "openai/gpt-oss", "openai/gpt-5", "deepseek/deepseek-v4", "xiaomi/mimo-v2.5")) or any(
        t in s for t in ("nemotron-3-ultra", "nemotron-3-nano-omni", "nemotron-3-super", "laguna-m", "lfm-2.5-1.2b-thinking", "gemma-4-31b"))
    if not bekannt:
        return []
    if _glm52(s):
        return ["high", "xhigh"]
    return _openai_kompatibel(s) if s.startswith("openai/") or "gpt" in s else BREIT


def stufen(anbieter: str, slug_roh: str) -> list:
    slug = slug_roh.strip().lower().removeprefix("openrouter/")
    a = anbieter.lower()
    if a == "openai":
        return _openai(slug)
    if a == "opencode":
        return _zen(slug)
    if a == "nvidia":
        return _nvidia(slug)
    if a == "anthropic":
        return _anthropic(slug)
    if a == "kimi-code-plan-global":
        return ["low", "high", "max"] if slug in KIMI else []
    if a == "google":
        if slug.startswith(("gemini-4-neon", "gemini-helium", "gemini-4-hydrogen")):
            return ["low", "medium", "high", "xhigh"]
        return BREIT
    return _openrouter(slug) if a == "openrouter" else []


def modell_string(anbieter: str, slug: str) -> str:
    """Wie ModelEntry.ModelString: Trägt der Slug den Anbieter schon vorn, kommt er nicht doppelt (außer bei NVIDIA, dort gehört er auch dann davor)."""
    if not anbieter:
        return slug
    return slug if anbieter.lower() != "nvidia" and slug.lower().startswith(f"{anbieter.lower()}/") else f"{anbieter}/{slug}"


def lokaler_slug(anbieter: str, slug: str) -> str:
    """Der Name des Modells innerhalb seines Anbieters, also das, was bei OpenCode hinter „anbieter/“ steht."""
    return modell_string(anbieter, slug).split("/", 1)[1]


def fuer_cli(anbieter: str, slug: str, cli: str, gemerkt: dict) -> list:
    """Was die Konsole für dieses Modell in diesem CLI anbietet: der am PC gemerkte Stand (effort-stufen.json), sonst die Tabelle; aktuelle OpenAI-Modelle immer die Tabelle."""
    if immer_fest(anbieter, slug):
        return stufen(anbieter, slug)
    schluessel = modell_string(anbieter, slug)
    wert = gemerkt.get(f"{schluessel} [{'claude-code' if cli == 'claude' else cli}]")
    # Der Stand ohne CLI-Zusatz gehört zum Zugang über OpenCode; für die eigenen CLIs der Anbieter gilt er nicht (MainViewModel am PC).
    if wert is None and cli == "opencode":
        wert = gemerkt.get(schluessel)
    # Ein leerer Stand sagt nichts über das Modell (etwa eine gescheiterte Abfrage am PC) und nimmt ihm nicht die Stufen der Tabelle.
    return wert if isinstance(wert, list) and wert else stufen(anbieter, slug)
