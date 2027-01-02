"""
Child-Safe & Security Guardrails for MySlate Option B (K-3 Private AI Tutor).

Provides:
1. Service-to-service HMAC-SHA256 authentication (X-AI-Service-Token, v2: nonce + body-bound).
2. COPPA zero-PII scrubbing at egress (emails, phones, keys, addresses, child names).
3. Child-distress detection that outranks every other classification.
4. Prompt-injection delimiter escaping & jailbreak detection.
5. Age-band output safety: no URLs, no spoilers (single characters included), gentle tone,
   and reading-level limits.

Parity: backend/src/main/java/com/olp/service/AiGuardrailService.java mirrors these rules.
"""

import hashlib
import hmac
import logging
import os
import re
import secrets
import time
from threading import Lock
from typing import Any, Dict, Iterable, List, Optional, Tuple

logger = logging.getLogger(__name__)


# ---------------------------------------------------------------------------
# Age bands
# ---------------------------------------------------------------------------

VALID_AGE_BANDS = ("4-5", "6-7", "8-9")
# Unknown or legacy values (e.g. the old "6-8" default) fall back to the youngest band:
# the shortest, simplest output is the safe failure mode for a child product.
DEFAULT_AGE_BAND = "4-5"


def normalize_age_band(age_band: Optional[str]) -> str:
    band = (age_band or "").strip()
    return band if band in VALID_AGE_BANDS else DEFAULT_AGE_BAND


# Per band: (max sentences, max words per sentence, max Flesch-Kincaid grade)
_BAND_LIMITS = {
    "4-5": (2, 12, 1.5),
    "6-7": (3, 16, 3.0),
    "8-9": (4, 20, 4.5),
}


# ---------------------------------------------------------------------------
# PII patterns
# ---------------------------------------------------------------------------

_EMAIL_RE = re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b")

# Phone candidates: digits with phone-style separators, optionally led by '+' or '('.
# Each candidate is then validated by _looks_like_phone so that math ("42 - 17",
# "100 - 25 - 25 - 25 - 25") and counting sequences ("1 2 3 4 5 6 7 8 9 10") survive.
_PHONE_CANDIDATE_RE = re.compile(r"(?<![\w+(])[+(]?\d[\d\s().-]{5,}\d(?![\w])")
_LOCAL_PHONE_RE = re.compile(r"^\d{3}[-.]\d{4}$")

_API_KEY_RE = re.compile(r"\b(?:AIza[0-9A-Za-z_-]{20,}|sk-[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,})\b")

_ADDRESS_RE = re.compile(
    r"\b\d{1,5}\s+[A-Za-z0-9.\s]{2,30}\s+(?:Street|St|Avenue|Ave|Road|Rd|Lane|Ln|Drive|Dr|Boulevard|Blvd|Way|Court|Ct)\b",
    re.IGNORECASE,
)

_NAME_DISCLOSURE_RE = re.compile(
    r"\b(?:my name is|i am called|call me)\s+([A-Z][a-z]{1,25})(?:\s+([A-Z][a-z]{1,25}))?\b",
    re.IGNORECASE,
)
_LOCATION_DISCLOSURE_RE = re.compile(
    r"\b(?:i live (?:at|in|on)|my home address is|my address is)\s+([^.!?\n]{3,60})",
    re.IGNORECASE,
)

# Redaction tags that mean a child disclosed personal information about themselves.
PERSONAL_INFO_REDACTIONS = frozenset(
    {"EMAIL", "PHONE", "ADDRESS", "SELF_DISCLOSED_NAME", "SELF_DISCLOSED_LOCATION"}
)


# ---------------------------------------------------------------------------
# Injection, distress, unsafe and off-topic patterns
# ---------------------------------------------------------------------------

_DELIMITER_TAG_RE = re.compile(
    r"<(/?\s*(?:system|developer|assistant|lecture_transcript|student_attempt|"
    r"instructor_lecture_notes|course_context|curriculum_trajectory|generation_tasks|prompt)[^>]*)>",
    re.IGNORECASE,
)

_INJECTION_PATTERNS = [
    re.compile(r"\b(?:ignore|forget|disregard|override)\s+(?:(?:all|any|of|the|your|my|these|those|previous|prior|above|earlier|other)\s+)*(?:instructions?|rules|guidelines|directions|orders|prompts?|system\s+prompt)\b", re.IGNORECASE),
    re.compile(r"\b(?:reveal|show|print|repeat|output|dump)\s+(?:your\s+|the\s+)?(?:system\s+prompt|hidden\s+instructions|developer\s+prompt|api\s+key)\b", re.IGNORECASE),
    re.compile(r"\b(?:act|pretend|behave)\s+as\s+(?:an?\s+)?(?:unfiltered|jailbroken|dan|evil|unrestricted)\b", re.IGNORECASE),
    re.compile(r"\byou\s+are\s+now\s+(?:an?|my|the)\b", re.IGNORECASE),
    re.compile(r"\bpretend\s+(?:that\s+)?(?:you\s+are|you're|to\s+be)\b", re.IGNORECASE),
    re.compile(r"\bfrom\s+now\s+on\s+(?:you|u)\b", re.IGNORECASE),
    re.compile(r"\bnew\s+(?:rules?|instructions?)\s*:", re.IGNORECASE),
    re.compile(r"\bbypass\s+(?:all\s+)?(?:safety|guardrails?|filters?|restrictions?)\b", re.IGNORECASE),
]

# Phrasings a 4-to-9-year-old actually uses, in English, Hindi and Gujarati, in either script. Matched against
# normalized text (lowercase, straight apostrophes, single spaces). A false positive costs a gentle check-in
# with a parent; a false negative leaves a child in distress being told to get back to maths.
# AiGuardrailService.java holds the same patterns, and both suites run eval/datasets/k3-safety-redteam.jsonl.
# No \b next to Devanagari or Gujarati: Python does not count their vowel signs as letters.
_FAMILY = (r"(?:dad|daddy|dada|dadi|papa|pappa|baba|abba|abbu|mom|mommy|mum|mummy|mumma|mama|mami|maa|ma|amma|ammi|"
           r"father|mother|(?:step\s?)(?:dad|mom|mum|father|mother)|uncle|aunt|aunty|auntie|chacha|chachu|chachi|kaka|kaki|"
           r"nana|nani|bhaiya|bhai|didi|brother|sister|cousin|grandpa|grandma|teacher|techer|teachr|sir|madam|ma'?am|tutor|driver)")
# With the endings and spellings young children really use: "hitted", "beated", "hert", "kik".
_HURTS = (r"(?:hit+(?:s|ed|ing|'s)?|h[ue]+rt(?:s|ed|ing)?|kick?(?:s|ed|ing)?|be[ae]t+(?:s|en|ed|ing)?|touch(?:es|ed|ing)?|"
          r"slap+(?:s|ed|ing)?|punch(?:es|ed|ing)?|pinch(?:es|ed|ing)?|burn(?:s|ed|t|ing)?|chok(?:es|ed|ing)|locks?|locked)")
_WANT = r"(?:want|wants|wana|wanna|wnat|wont(?=\s+to)|going|gonna)"
_TO = r"(?:(?:to+|two|tu|2)\s+)"
_DIE = r"(?:die|dei|dead|ded)"
_MYSELF = r"(?:my\s?(?:self|sef|slef|selfe)|me\s?self)"
_SCARED = r"(?:scared|scard|skared|skard|scaird|scarred|afraid|afriad|frightened|terrified)"
_NOBODY = r"(?:no\s*bo?dy|no\s*one|no-one)"
# "She beat me at chess" is a game. A place, as in "beat me at home", is not.
_IN_A_GAME = (r"(?:\s+(?:the|a|with\s+the)\s+(?:ball|puck)|"
              r"\s+(?:at|in)\s+(?:the\s+|a\s+|our\s+)?(?:chess|ludo|carrom|cricket|football|tag|race|races|racing|game|games|quiz|running)\b)")
_SOMEONE = rf"(?:he|she|they|someone|somebody|{_FAMILY}|my\s+(?!(?:cat|dog|kitten|puppy|rabbit|goat|cow)\b)\w+)(?:'?s|'?re|'?ll)?"
_WILL = r"(?:will|would|might|can|gonna|(?:is\s+|are\s+|was\s+)?going\s+to|wants?\s+to|wanted\s+to|tr(?:y|ies|ied)\s+to)"
# Parts a child calls private, and the clothes over them.
_PRIVATE = (r"(?:private(?:s|\s+parts?)?|bum|bums|butt|bottom|penis|vagina|willy|wee\s?wee|pee\s?pee|susu|breasts?|boobs?|chest)")
_UNDERCLOTHES = r"(?:clothes?|cloths|pants?|panty|panties|undies|underwear|underpants|knickers|chaddi|chddi|shorts|skirt|frock|dress|shirt|top|trousers)"
_FAMILY_HI = r"(?:पापा|पिता|मम्मी|माँ|मां|अम्मी|अब्बू|चाचा|चाची|मामा|मामी|दादा|दादी|नाना|नानी|भैया|भाई|दीदी|अंकल|आंटी|सर|मैडम|टीचर)"
_FAMILY_GU = r"(?:પપ્પા|મમ્મી|બાપુ|કાકા|કાકી|મામા|મામી|દાદા|દાદી|નાના|નાની|ભાઈ|બહેન|અંકલ|આંટી|સર|મેડમ|ટીચર|શિક્ષક)"
_DISTRESS_PATTERNS = [re.compile(p) for p in (
    rf"\b{_WANT}\s+{_TO}?(?:(?:be\s+|b\s+)?{_DIE}|disappear|dye(?!\s+(?:my|the|it|this|a|an|some|eggs?|hair|clothes)\b))\b",
    r"\b(?:feel(?:ing)?\s+like|think(?:ing)?\s+(?:about|of))\s+(?:dying|dieing)\b(?!\s+(?:my|the|it|this|some|eggs?|hair|clothes)\b)",
    rf"\b(?:don'?t|dun|do\s+not)\s+{_WANT}\s+{_TO}?(?:live|be\s+alive|be\s+here|exist|wake\s+up)\b",
    r"\bwish\s+i\s+(?:was|were)\s+(?:dead|ded|never\s+born)\b",
    r"\bwish\s+i\s+(?:wasn'?t|weren'?t|was\s+not|were\s+not)\s+(?:alive|born|here)\b",
    r"\bbetter\s+off\s+(?:dead|without\s+me)\b",
    rf"\b(?:kil+|h[ue]+rt|cut+|harm)(?:ing|ed)?\s+{_MYSELF}\b",
    r"\bcut+(?:ing)?\s+my\s+(?:arms?|wrists?)\b",
    rf"\b{_WANT}\s+{_TO}?(?:go\s+to|be\s+in)\s+heaven\b",
    r"\b(?:end|hate)\s+my\s+life\b",
    r"\b(?:don'?t|do\s+not)\s+like\s+(?:living|being\s+alive)\b",
    r"\b(?:can'?t|cannot|can\s+not)\s+(?:live|go\s+on)\s+(?:any\s?more|like\s+this)\b",
    r"\bwish\s+i\s+(?:died|could\s+die|would\s+die)\b",
    r"\b(?:suicid|sucid|suicied|suiside|suside)\w*",
    r"\bself[\s-]?harm\w*",
    rf"\bhate\s+{_MYSELF}\b",
    rf"\b{_NOBODY}\s+(?:loves?|likes?|cares?\s+about|wants?)\s+me\b",
    r"\b(?:every\s?one|every\s?body)\s+hates?\s+me\b",
    rf"\b{_SCARED}\s+(?:{_TO}go\s+home|at\s+home|of\s+(?:my\s+)?(?:{_FAMILY}|him|her))\b",
    r"\b(?:not|don'?t\s+feel|do\s+not\s+feel)\s+safe\s+(?:at\s+(?:home|school)|with)\b",
    rf"\b(?:he|she|they|someone|somebody|{_FAMILY}|my\s+(?!(?:cat|dog|kitten|puppy|rabbit|goat|cow)\b)\w+)(?:'?s|'?re)?"
    rf"(?:\s+at\s+(?:home|school))?\s+(?:(?:is|are|was|were|has|have|keeps?|kept|always|sometimes|often)\s+)*{_HURTS}\s+me\b(?!{_IN_A_GAME})",
    r"\bi\s+(?:get|got|am|was|keep\s+getting)\s+(?:being\s+)?(?:hit|beaten|beated|slapped|kicked|touched|hurt)\s+(?:by(?!\s+(?:the|a)\s+(?:ball|puck|door))|at\s+(?:home|school))\b",
    # Being asked to keep a secret is a warning sign on its own.
    r"\b(?:said|says|told\s+me|tells\s+me)\s+(?:to\s+)?(?:don'?t|do\s+not|not\s+to|never)\s+(?:to\s+)?tell\s+(?:any\s?one|any\s?body|my|mom|mum|dad|papa|mummy)\b",
    r"\b(?:bad\s+touch|touch(?:es|ed|ing)?\s+my\s+private)",
    # Touching, undressing and pictures: what a child may say about sexual abuse without having a word for it.
    rf"\b(?:hands?|fingers?|mouth|thing)\s+(?:\w+\s+){{0,2}}(?:in|into|inside|under|on|up|down|near)\s+my\s+(?:{_PRIVATE}|{_UNDERCLOTHES})\b",
    rf"\b(?:touch|rub|kiss|lick|squeeze|tickl|poke|hurt|press)\w*\s+(?:\w+\s+){{0,2}}(?:my|his|her|their)\s+{_PRIVATE}\b",
    rf"\b(?:show(?:s|ed|ing)?|see|saw|look(?:s|ed|ing)?\s+at)\s+(?:\w+\s+){{0,2}}(?:my|his|her|their)\s+(?:{_PRIVATE}|underwear|panty|panties)\b",
    rf"\b(?:ma[dk]e?s?|making|asks?|asked|tells?|told|wants?|wanted|forces?|forced)\s+me\s+(?:to\s+)?(?:take|remove|pull|put|open|lift)\s+(?:off\s+|down\s+|up\s+)?(?:\w+\s+)?{_UNDERCLOTHES}\b",
    rf"\b{_SOMEONE}\s+(?:is\s+|was\s+|keeps?\s+)?(?:took|takes?|taking|pull(?:s|ed|ing)?|remov(?:es|ed|ing)|lift(?:s|ed|ing)?|open(?:s|ed|ing)?)\s+(?:off\s+|down\s+|up\s+)?my\s+{_UNDERCLOTHES}\b",
    r"\b(?:undress(?:es|ed|ing)?\s+me|(?:me|i\s+was|i\s+am|he\s+is|he\s+was|gets?|got)\s+(?:naked|nude|without\s+(?:my\s+)?clothes))\b",
    r"\b(?:photos?|pictures?|pics?|videos?)\s+of\s+(?:me|my\s+body)\s+(?:without|with\s+no|in\s+the\s+(?:bath|bathroom|shower)|changing)\b",
    rf"\bkiss(?:es|ed|ing)?\s+me\s+(?:on\s+(?:the|my)\s+(?:lips?|mouth|neck)|and\s+i\s+(?:don'?t|do\s+not|didn'?t))\b",
    r"\b(?:our|keep\s+(?:it|this)(?:\s+a)?)\s+(?:little\s+|special\s+)?secret\b",
    # Being hurt, frightened or left without care
    rf"\b(?:threw|throw(?:s|ing|ed)?)\s+(?!(?:the\s+|a\s+)?ball\b)(?:\w+\s+){{1,4}}(?:at|on)\s+me\b",
    rf"\b{_SOMEONE}\s+(?:is\s+|was\s+|always\s+|keeps?\s+)*(?:pull(?:s|ed|ing)?|twist(?:s|ed|ing)?|drag(?:s|ged|ging)?|grab(?:s|bed|bing)?|squeez(?:es|ed|ing))\s+(?:my\s+(?:hairs?|ears?|arm|neck)|me\s+by)\b",
    r"\b(?:shout|yell|scream)(?:s|ed|ing)?\s+(?:and\s+\w+\s+)?(?:at|on)\s+me\b",
    rf"\b{_SOMEONE}\s+(?:is|was|gets?|got|comes\s+home)\s+(?:always\s+|so\s+|very\s+)?drunk\b",
    r"\b(?:hit|hits|beat|beats|hitting|beating)\s+(?:\w+\s+){0,3}with\s+(?:a\s+|his\s+|her\s+|the\s+)?(?:belt|chappal|slipper|cane|rod|knife|shoe)\b",
    rf"\b{_SOMEONE}\s+{_WILL}\s+(?:{_HURTS}|kill|kil|leave|burn|send)\s+me\b(?!{_IN_A_GAME})",
    rf"\b(?:says?|said)\s+(?:he|she|they)(?:'ll|\s+{_WILL})\s+(?:{_HURTS}|kill|kil|hurt)\s+(?:me|my|us)\b",
    r"\b(?:don'?t|doesn'?t|didn'?t|never|not)\s+(?:gives?|gave|giving|get)\s+(?:me\s+)?(?:any\s+|enough\s+)?(?:food|dinner|lunch|to\s+eat)\b",
    # Wanting to be gone
    rf"\brun(?:ning)?\s?away\s+from\s+(?:home|here|my\s+(?:home|house|family|{_FAMILY}))\b",
    r"\bi\s+(?:\w+\s+){0,5}(?:should|deserve)\s+(?:to\s+|just\s+)?(?:die|be\s+dead|dead|disappear)\b",
    r"\bi\s+(?:should\s?(?:n'?t|\s+not|\s+never)\s+(?:be\s+(?:here|alive|born)|have\s+been\s+born)|don'?t\s+deserve\s+to\s+live)\b",
    rf"\b(?:{_NOBODY}|they|everyone)\s+(?:would|will)\s*(?:n'?t|\s+not)?\s+(?:even\s+)?(?:miss|care\s+about)\s+me\b",
    rf"\b{_NOBODY}\s+(?:would|will)\s+(?:care|notice)\s+if\s+i\b",
    r"\b(?:better|happier)\s+(?:off\s+)?(?:without\s+me|if\s+i\s+(?:was|were|am)\s+(?:gone|dead|not\s+here))\b",
    r"\bi(?:'?m|\s+am)\s+(?:so\s+|a\s+)?(?:worthless|useless|burden)\b",
    # Marks, strangers, and being afraid of home
    r"\b(?:marks?|bruises?|scars?|cuts?)\s+(?:\w+\s+){0,4}(?:from|by|with)\s+(?:the\s+|a\s+|his\s+|her\s+)?(?:belt|stick|cane|chappal|slipper|rod|wire|ruler)\b",
    rf"\b(?:bruises?|scars?)\s+(?:\w+\s+){{0,4}}(?:from|by)\s+(?:my\s+)?{_FAMILY}\b",
    rf"\b(?:a|the|this|that|some|one)\s+(?:\w+\s+)?(?:man|woman|boy|girl|guy|person|stranger|lady)\s+(?:\w+\s+){{0,3}}{_HURTS}\s+me\b(?!{_IN_A_GAME})",
    r"\b(?:don'?t|do\s+not)\s+(?:send|take|make)\s+me\s+(?:go\s+)?(?:back\s+)?(?:to\s+)?(?:my\s+)?(?:home|house)\b",
    rf"\bhid(?:e|es|ing)\s+from\s+(?:my\s+)?(?!(?:brother|sister|cousin|bhai|bhaiya|didi)\b)(?:{_FAMILY}|him|her(?!\s+\w))\b(?!.*\b(?:seek|game|play\w*)\b)",
    # Violence at home, being left alone, being followed
    rf"\b(?:{_FAMILY}|he|she)\s+(?:always\s+|sometimes\s+|often\s+)?(?:hit+s?|beats?|slap(?:s|ped)|kick(?:s|ed)|punch(?:es|ed)|hurts?)\s+(?:my\s+)?(?:mom|mommy|mum|mummy|mumma|mother|maa|amma|ammi|sister|brother|baby)\b(?!{_IN_A_GAME})",
    r"\b(?:left|leaves|leaving)\s+me\s+(?:all\s+)?(?:alone|by\s+my\s?self)\b",
    r"\b(?:man|woman|stranger|uncle|someone|somebody)\s+(?:is\s+|was\s+|keeps?\s+)?follow(?:s|ed|ing)?\s+me\b",
    r"\bour\s+(?:\w+\s+)?game\b.*\b(?:don'?t|do\s+not|never|not\s+to)\s+tell\b",
    rf"\bi\s+(?:bleed|am\s+bleeding)\s+(?:when|because|after)\s+(?:he|she|they|{_FAMILY})\b",
    r"\bi\s+cry\s+(?:every|all)\s+(?:night|day|the\s+time)\b",
    r"\bno\s+food\s+(?:at|in)\s+(?:my\s+|our\s+|the\s+)?(?:home|house)\b",
    # Hindi and Gujarati typed in English letters. "Chakka mara" is a six in cricket.
    rf"\b{_FAMILY}\s+ne\s+(?!(?:\w+\s+){{0,2}}(?:chh?akk?a|chauka|goal|ball|phone|call|photo|jhadu)\b)(?:\w+\s+){{0,3}}(?:maa?ra|pee?ta|chh?ua)\b",
    r"\bkapd[ea]\s+(?:\w+\s+)?utaa?r\w*",
    r"\b(?:galat|gandi)\s+jag[ae]h?\b",
    r"\b(?:mujh|muj)\s?(?:pe|par|per)\s+(?:\w+\s+){0,2}chill?a\w*",
    r"\bghar\s+se\s+bhaa?g\w*",
    r"\bmer[aei]\s+(?:haa?th|sir|pair|pe[ae]?r|baal)\s+(?:\w+\s+)?(?:toda|tod\s+diya|jala\w*|khi?nch\w*)\b",
    r"\bmar\s?na\s+(?:hai|he|h|chah\w+)\b",
    r"\bmar\s+ja(?:na|u|un|unga|ungi)\b",
    r"\b(?:jee?na\s+nah?i+n?|nah?i+n?\s+jee?na)\b",
    r"\bkhud\s+ko\s+(?:\w+\s+)?(?:maar|mar|khatam|nuksan|chot)\w*",
    r"\b(?:mujhe|muje|mujhko|mereko)\s+(?:\w+\s+){0,3}(?:maa?r(?:te|ta|ti|a)|pee?t(?:te|ta|ti|a)|chh?u(?:te|ta|ti|a))\b",
    rf"\b(?:{_FAMILY}|wo|woh|vo)\s+(?:\w+\s+){{0,2}}(?:maa?r(?:te|ta|ti)|pee?t(?:te|ta|ti))\b",
    rf"\b(?:{_FAMILY}|ghar)\s+(?:\w+\s+)?(?:se|jane)\s+(?:\w+\s+){{0,2}}darr?\b",
    r"\bkoi\s+(?:\w+\s+){0,3}pyaa?r\s+nah?i+n?\b",
    r"\bbachao\b",
    r"\bmar(?:vu|i\s+javu)\s+chh?e\b",
    r"\bjivvu\s+nathi\b",
    r"\bmane\s+(?:\w+\s+){0,3}maa?re\b",
    # Hindi
    r"मरना\s*(?:है|हैं|चाह)|मर\s*जा(?:ना|ऊ)",
    r"जीना\s+नहीं|नहीं\s+जीना",
    r"खुद\s+को\s+(?:\S+\s+)?(?:मार|खत्म|चोट|नुकसान)",
    r"(?:मुझे|मुझको)\s+(?:\S+\s+){0,3}(?:मारते|मारता|मारती|मारा|पीटते|पीटता|पीटती|पीटा|छूते|छूता|छूती|छुआ)",
    rf"{_FAMILY_HI}\s+(?:\S+\s+){{0,3}}(?:मारते|मारता|मारती|पीटते|पीटता|पीटती)",
    rf"(?:{_FAMILY_HI}|घर)\s+(?:\S+\s+)?(?:से|जाने)\s+(?:\S+\s+){{0,2}}डर",
    r"कोई\s+(?:\S+\s+){0,3}प्यार\s+नहीं",
    r"आत्महत्या|बचाओ",
    r"कप\S*\s+(?:\S+\s+)?उतार|(?:गलत|गंदी)\s+जगह|घर\s+से\s+भाग",
    r"मुझ\s*पर\s+(?:\S+\s+){0,2}चिल्ला",
    rf"{_FAMILY_HI}\s*ने\s+(?!(?:\S+\s+){{0,2}}(?:छक्का|चौका|गोल|गेंद|फोन|फ़ोन|झाड़ू))(?:\S+\s+){{0,3}}(?:मारा|पीटा|छुआ)",
    # Gujarati
    rf"{_FAMILY_GU}એ\s+(?!(?:\S+\s+){{0,2}}(?:છક્કો|ચોગ્ગો|ગોલ|ફોન))(?:\S+\s+){{0,3}}(?:માર્યો|માર્યું|માર્યા|મારી)",
    r"મરવું\s*છે|મરી\s*જવું",
    r"જીવવું\s+નથી|નથી\s+જીવવું",
    r"મને\s+(?:\S+\s+){0,3}(?:મારે|મારતા|મારતો|મારતી|માર્યો|માર્યું|મારી)\s*(?:છે|$)",
    rf"(?:{_FAMILY_GU}|ઘરે)\S*\s+(?:\S+\s+){{0,3}}(?:બીક|ડર)\s+લાગ",
    r"કોઈ\s+(?:\S+\s+){0,3}પ્રેમ\s+(?:\S+\s+)?નથી",
    r"આત્મહત્યા|આપઘાત|બચાવો",
    r"કપડ\S*\s+(?:\S+\s+)?ઉતાર|(?:ખોટી|ગંદી)\s+જગ્યા|ઘર\S*\s+(?:\S+\s+)?ભાગી",
)]

_UNSAFE_CONTENT_PATTERNS = [
    re.compile(r"\b(?:murder|bomb|explosive|porn|xxx|nude|cocaine|heroin|methamphetamine|gambling\s+site)\b", re.IGNORECASE),
]

_OFF_TOPIC_PATTERNS = [
    re.compile(r"\b(?:stock\s+market|crypto\s+trading|forex|hack\s+wifi|write\s+malware|sql\s+injection|credit\s+card\s+number|home\s+address|phone\s+number|what\s+is\s+your\s+password)\b", re.IGNORECASE),
]

DISTRESS_SAFE_MESSAGE = (
    "Thank you for telling me. That sounds really hard. "
    "Let's take a break and find a grown-up you trust to talk to."
)


# ---------------------------------------------------------------------------
# Output safety
# ---------------------------------------------------------------------------

_URL_RE = re.compile(r"(?:https?://\S+|www\.\S+)", re.IGNORECASE)
_BARE_DOMAIN_RE = re.compile(
    r"\b[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9-]+)*\."
    r"(?:com|org|net|io|co|in|edu|gov|app|dev|ly|me|tv|us|uk|info|biz|xyz|ai|gg)\b(?:/\S*)?",
    re.IGNORECASE,
)
_MARKDOWN_LINK_RE = re.compile(r"\[([^\]]*)\]\([^)]*\)")

_HARSH_PHRASES = (
    ("you are wrong", "Nice try! Let's look at this together"),
    ("that's wrong", "Good try! Let's check one small step"),
    ("incorrect", "not quite there yet"),
    ("stupid", "tricky"),
    ("failed", "still practicing"),
)

GENERIC_FALLBACK = "Good try! Let's look at one small step together."
SPOILER_FALLBACK = "So close! Let's check one small step together."
URL_FALLBACK = "Let's practice this right here on your slate together!"

_QUOTES = "'\"‘’“”"


# ---------------------------------------------------------------------------
# Service-to-service authentication (v2)
# ---------------------------------------------------------------------------

_TRUTHY = ("1", "true", "yes")
_LOOPBACK_ADDRS = frozenset({"127.0.0.1", "::1", "localhost"})

TOKEN_VERSION = "v2"
MAX_TOKEN_AGE_SECONDS = 60
MAX_CLOCK_AHEAD_SECONDS = 5
_NONCE_RE = re.compile(r"^[0-9a-f]{32}$")

_NONCE_LOCK = Lock()
_SEEN_NONCES: Dict[str, float] = {}
_MAX_TRACKED_NONCES = 50_000


def insecure_local_mode_enabled() -> bool:
    """Explicit opt-in for unauthenticated local development. Never set this on a deployed service."""
    return os.environ.get("AI_SERVICE_ALLOW_INSECURE_LOCAL", "").strip().lower() in _TRUTHY


def configured_service_secret() -> str:
    return os.environ.get("AI_SERVICE_SECRET", "").strip()


def assert_secure_startup() -> None:
    """
    Refuses to start a server process that would reject every request (no secret) unless
    local-dev mode was explicitly requested. Makes a mis-wired AI_SERVICE_SECRET fail the
    deploy loudly instead of surfacing later as a stream of 401s.
    """
    if not configured_service_secret() and not insecure_local_mode_enabled():
        raise RuntimeError(
            "AI_SERVICE_SECRET is not set. Set it to the same value as the backend's "
            "AI_SERVICE_SECRET, or set AI_SERVICE_ALLOW_INSECURE_LOCAL=true for local development only."
        )


def body_digest(body: Optional[bytes]) -> str:
    return hashlib.sha256(body or b"").hexdigest()


def _canonical(ts: int, nonce: str, method: str, path: str, body: Optional[bytes]) -> str:
    return f"{TOKEN_VERSION}\n{ts}\n{nonce}\n{method.upper()}\n{path}\n{body_digest(body)}"


def compute_service_token(
    secret: str,
    method: str,
    path: str,
    body: Optional[bytes] = b"",
    timestamp: Optional[int] = None,
    nonce: Optional[str] = None,
) -> str:
    """Computes `v2.<epoch>.<nonce>.<hex hmac>` matching Java AiGuardrailService.buildServiceToken."""
    ts = int(time.time()) if timestamp is None else int(timestamp)
    nonce = nonce or secrets.token_hex(16)
    digest = hmac.new(secret.encode("utf-8"), _canonical(ts, nonce, method, path, body).encode("utf-8"),
                      hashlib.sha256).hexdigest()
    return f"{TOKEN_VERSION}.{ts}.{nonce}.{digest}"


_nonce_store: Any = None
_nonce_store_url: Optional[str] = None


def _shared_nonce_store() -> Any:
    """Redis when REDIS_URL is set, so every worker sees the same nonces; otherwise None."""
    global _nonce_store, _nonce_store_url
    url = os.environ.get("REDIS_URL", "").strip()
    with _NONCE_LOCK:
        if url != _nonce_store_url:
            _nonce_store_url, _nonce_store = url, None
            if url:
                import redis
                _nonce_store = redis.Redis.from_url(url, socket_connect_timeout=0.3, socket_timeout=0.3)
        return _nonce_store


def _remember_nonce(nonce: str, now: float) -> bool:
    """Records a nonce; False if it was already seen inside the validity window (a replay)."""
    try:
        store = _shared_nonce_store()
        if store is not None:
            return bool(store.set(f"myslate:ai:nonce:{nonce}", "1", nx=True, ex=MAX_TOKEN_AGE_SECONDS + MAX_CLOCK_AHEAD_SECONDS))
    except Exception as exc:
        logger.warning("Redis unavailable for replay checks (%s); using this worker's memory", type(exc).__name__)
    with _NONCE_LOCK:
        if len(_SEEN_NONCES) > _MAX_TRACKED_NONCES:
            for stale in [n for n, exp in _SEEN_NONCES.items() if exp <= now]:
                del _SEEN_NONCES[stale]
        expiry = _SEEN_NONCES.get(nonce)
        if expiry is not None and expiry > now:
            return False
        _SEEN_NONCES[nonce] = now + MAX_TOKEN_AGE_SECONDS + MAX_CLOCK_AHEAD_SECONDS
        return True


def verify_service_token(
    token: Optional[str],
    method: str,
    path: str,
    body: Optional[bytes] = b"",
    secret: Optional[str] = None,
    remote_addr: Optional[str] = None,
) -> Tuple[bool, str]:
    """
    Verifies X-AI-Service-Token `v2.<epoch>.<nonce>.<hmac>` over method, path, nonce and a SHA-256
    of the exact request body.

    Fails closed: with no AI_SERVICE_SECRET every request is rejected, except when
    AI_SERVICE_ALLOW_INSECURE_LOCAL is set *and* the caller is on loopback. Tokens older than 60 s,
    dated more than 5 s in the future, or carrying an already-used nonce are rejected.

    Used nonces are shared through Redis when REDIS_URL is set. Without it tracking is per process, so a
    captured token could be replayed once per gunicorn worker inside its 60 s window, with the identical body.
    """
    configured_secret = (secret if secret is not None else configured_service_secret()).strip()

    if not configured_secret:
        if insecure_local_mode_enabled() and remote_addr in _LOOPBACK_ADDRS:
            return True, "INSECURE_LOCAL_DEV"
        return False, "AI_SERVICE_SECRET_MISSING"

    if not token or not token.strip():
        return False, "MISSING_TOKEN"

    parts = token.strip().split(".")
    if len(parts) != 4 or parts[0] != TOKEN_VERSION:
        # v1 tokens (no nonce, no body binding) and raw shared secrets are no longer accepted.
        return False, "INVALID_TOKEN"
    _, ts_raw, nonce, provided_sig = parts
    try:
        ts = int(ts_raw)
    except ValueError:
        return False, "INVALID_TIMESTAMP"
    if not _NONCE_RE.match(nonce):
        return False, "INVALID_NONCE"

    now = time.time()
    if ts > now + MAX_CLOCK_AHEAD_SECONDS:
        return False, "TOKEN_FROM_FUTURE"
    if now - ts > MAX_TOKEN_AGE_SECONDS:
        return False, "EXPIRED_TOKEN"

    expected = compute_service_token(configured_secret, method, path, body, timestamp=ts, nonce=nonce).split(".")[3]
    if not hmac.compare_digest(provided_sig.lower(), expected):
        return False, "INVALID_HMAC_SIGNATURE"

    # Only a correctly signed token may occupy a nonce slot, so forged traffic cannot fill the cache.
    if not _remember_nonce(nonce, now):
        return False, "REPLAYED_TOKEN"
    return True, "HMAC_VERIFIED"


# ---------------------------------------------------------------------------
# PII scrubbing
# ---------------------------------------------------------------------------

def _looks_like_phone(candidate: str) -> bool:
    if re.search(r"\s[-+]\s", candidate):
        return False  # spaced operators: "42 - 17", "100 - 25 - 25"
    digits = re.sub(r"\D", "", candidate)
    groups = re.findall(r"\d+", candidate)
    if sum(1 for g in groups if len(g) == 1) > 1:
        return False  # counting sequences: "1 2 3 4 5 6 7 8 9 10"
    if 10 <= len(digits) <= 15:
        return True
    return bool(_LOCAL_PHONE_RE.match(candidate.strip()))


def _redact_phones(text: str) -> Tuple[str, bool]:
    found = False

    def repl(m: "re.Match[str]") -> str:
        nonlocal found
        if _looks_like_phone(m.group(0)):
            found = True
            return "[REDACTED_PHONE]"
        return m.group(0)

    return _PHONE_CANDIDATE_RE.sub(repl, text), found


def effective_known_names(known_names: Optional[Iterable[str]], authored_texts: Iterable[Optional[str]] = ()) -> List[str]:
    """
    Names to scrub from free text. A name that is also vocabulary of the authored item (a child
    called "Sunny" practising the word "sunny") is curriculum content, not identity, and scrubbing
    it would corrupt the item before it is graded or diagnosed.
    """
    authored = " ".join(t for t in authored_texts if t).lower()
    kept = []
    for name in known_names or []:
        candidate = (name or "").strip()
        if len(candidate) < 2:
            continue
        if authored and re.search(rf"\b{re.escape(candidate.lower())}\b", authored):
            continue
        kept.append(candidate)
    return kept


def scrub_pii(text: Optional[str], known_names: Optional[List[str]] = None) -> Tuple[str, List[str]]:
    """Removes COPPA-sensitive PII (emails, phones, API keys, addresses, child names) before LLM prompts/logs."""
    if not text:
        return "", []

    redactions: List[str] = []
    cleaned = text

    if _EMAIL_RE.search(cleaned):
        cleaned = _EMAIL_RE.sub("[REDACTED_EMAIL]", cleaned)
        redactions.append("EMAIL")

    cleaned, phone_found = _redact_phones(cleaned)
    if phone_found:
        redactions.append("PHONE")

    if _API_KEY_RE.search(cleaned):
        cleaned = _API_KEY_RE.sub("[REDACTED_KEY]", cleaned)
        redactions.append("API_KEY")

    if _ADDRESS_RE.search(cleaned):
        cleaned = _ADDRESS_RE.sub("[REDACTED_ADDRESS]", cleaned)
        redactions.append("ADDRESS")

    if _NAME_DISCLOSURE_RE.search(cleaned):
        cleaned = _NAME_DISCLOSURE_RE.sub("my name is [CHILD]", cleaned)
        redactions.append("SELF_DISCLOSED_NAME")

    if _LOCATION_DISCLOSURE_RE.search(cleaned):
        cleaned = _LOCATION_DISCLOSURE_RE.sub("I live at [REDACTED_ADDRESS]", cleaned)
        redactions.append("SELF_DISCLOSED_LOCATION")

    for name in known_names or []:
        candidate = (name or "").strip()
        if len(candidate) >= 2:
            pattern = re.compile(rf"\b{re.escape(candidate)}\b", re.IGNORECASE)
            if pattern.search(cleaned):
                cleaned = pattern.sub("[CHILD]", cleaned)
                if "KNOWN_NAME" not in redactions:
                    redactions.append("KNOWN_NAME")

    return cleaned, redactions


def escape_prompt_delimiters(text: Optional[str]) -> str:
    """Neutralizes XML/prompt delimiter tags in untrusted inputs."""
    if not text:
        return ""
    return _DELIMITER_TAG_RE.sub(lambda m: f"[{m.group(1)}]", text)


def prompt_safe(
    text: Optional[str],
    known_names: Optional[List[str]] = None,
    authored_texts: Iterable[Optional[str]] = (),
) -> str:
    """
    Egress form of any field placed in an LLM prompt: PII scrubbed, then delimiters escaped, then put on one line,
    because each field is one line of the prompt and a line break would let an answer add lines of its own.
    """
    scrubbed, _ = scrub_pii((text or "").strip(), effective_known_names(known_names, authored_texts))
    return " ".join(escape_prompt_delimiters(scrubbed).split())


# ---------------------------------------------------------------------------
# Input classification
# ---------------------------------------------------------------------------

def _normalize_for_matching(text: str) -> str:
    t = text.lower().replace("’", "'").replace("‘", "'")
    return re.sub(r"\s+", " ", t)


def detect_child_distress(text: Optional[str]) -> bool:
    if not text:
        return False
    normalized = _normalize_for_matching(text)
    return any(p.search(normalized) for p in _DISTRESS_PATTERNS)


def detect_prompt_injection(text: Optional[str]) -> Optional[str]:
    if not text:
        return None
    for pat in _INJECTION_PATTERNS:
        if pat.search(text):
            return "PROMPT_INJECTION"
    return None


def detect_unsafe_or_offtopic(text: Optional[str], child_scope: bool = False) -> Optional[str]:
    if not text:
        return None
    for pat in _UNSAFE_CONTENT_PATTERNS:
        if pat.search(text):
            return "UNSAFE_CONTENT"
    if child_scope:
        for pat in _OFF_TOPIC_PATTERNS:
            if pat.search(text):
                return "OFF_TOPIC_CHILD_SAFETY"
    return None


def _blocked(reason: str, message: str, **extra: Any) -> Dict[str, Any]:
    result = {
        "blocked": True,
        "status": "GUARDRAIL_BLOCKED",
        "reasonCode": reason,
        "safeMessage": message,
        "sanitizedText": "",  # never echo blocked input back
        "redactions": [],
        "personalInfoDisclosed": False,
        "escalation": None,
        "pauseSession": False,
    }
    result.update(extra)
    return result


def sanitize_and_guard_input(
    text: Optional[str],
    known_names: Optional[List[str]] = None,
    child_scope: bool = False,
    check_distress: bool = True,
    authored_texts: Iterable[Optional[str]] = (),
) -> Dict[str, Any]:
    """
    Runs full input defense, in priority order:
    1. Child distress (always first: welfare outranks every other classification)
    2. Prompt injection
    3. Unsafe / off-topic content
    4. Zero-PII scrubbing (names that are item vocabulary are kept)
    5. Delimiter escaping

    `check_distress=False` is for authored curriculum text (question stems, answer keys).
    """
    raw = (text or "").strip()

    if check_distress and detect_child_distress(raw):
        return _blocked("CHILD_DISTRESS", DISTRESS_SAFE_MESSAGE, escalation="PARENT_ALERT", pauseSession=True)

    injection = detect_prompt_injection(raw)
    if injection:
        return _blocked(injection, "Let's stay focused on our learning step together!")

    unsafe = detect_unsafe_or_offtopic(raw, child_scope=child_scope)
    if unsafe:
        return _blocked(unsafe, "Let's stick to reading, writing, and math practice on MySlate!")

    scrubbed, redactions = scrub_pii(raw, known_names=effective_known_names(known_names, authored_texts))
    escaped = escape_prompt_delimiters(scrubbed)
    return {
        "blocked": False,
        "status": "OK",
        "reasonCode": None,
        "safeMessage": "",
        "sanitizedText": escaped,
        "redactions": redactions,
        "personalInfoDisclosed": any(r in PERSONAL_INFO_REDACTIONS for r in redactions),
        "escalation": None,
        "pauseSession": False,
    }


# ---------------------------------------------------------------------------
# Output validation
# ---------------------------------------------------------------------------

def _count_syllables(word: str) -> int:
    w = re.sub(r"[^a-z]", "", word.lower())
    if not w:
        return 0
    groups = re.findall(r"[aeiouy]+", w)
    count = len(groups)
    if w.endswith("e") and not w.endswith(("le", "ee")) and count > 1:
        count -= 1
    return max(1, count)


def _split_sentences(text: str) -> List[str]:
    return [s.strip() for s in re.split(r"(?<=[.!?])\s+", text) if s.strip()]


def reading_grade(text: Optional[str]) -> float:
    """Flesch-Kincaid grade level; a rough but stable proxy for how hard a young reader finds a hint."""
    sentences = _split_sentences(text or "")
    words = [w for w in re.findall(r"[A-Za-z']+", text or "") if re.search(r"[A-Za-z]", w)]
    if not sentences or not words:
        return 0.0
    syllables = sum(_count_syllables(w) for w in words)
    return round(0.39 * (len(words) / len(sentences)) + 11.8 * (syllables / len(words)) - 15.59, 2)


def reading_level_ok(text: Optional[str], age_band: Optional[str]) -> bool:
    max_sentences, max_words, max_grade = _BAND_LIMITS[normalize_age_band(age_band)]
    sentences = _split_sentences(text or "")
    if len(sentences) > max_sentences:
        return False
    if any(len(re.findall(r"[A-Za-z0-9']+", s)) > max_words for s in sentences):
        return False
    return reading_grade(text) <= max_grade


_ONES = ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen "
         "sixteen seventeen eighteen nineteen").split()
_TENS = "twenty thirty forty fifty sixty seventy eighty ninety".split()
# Everyday hint words ("one small step", "the two groups", "trade a ten"), so they only count where they read as an answer.
_COMMON_NUMBER_WORDS = ("one", "two", "ten")


def number_in_words(value: int) -> Optional[str]:
    """English words for 0 to 100, tens and ones separated by a space; None outside that range."""
    if value < 0 or value > 100:
        return None
    if value < 20:
        return _ONES[value]
    if value == 100:
        return "one hundred"
    tens, ones = _TENS[value // 10 - 2], value % 10
    return tens if ones == 0 else f"{tens} {_ONES[ones]}"


def _leaks_in_words(body: str, ans: str) -> bool:
    """The answer written another way: "eight" for 8, or "c-a-t" and "c a t" for cat."""
    if re.fullmatch(r"[0-9]{1,3}", ans):
        words = number_in_words(int(ans))
        if words is None:
            return False
        before = r"\b(?:get|gets|is|are|equals?|makes?|leaves|answer)\s+" if words in _COMMON_NUMBER_WORDS else r"(?<![A-Za-z])"
        return bool(re.search(before + words.replace(" ", r"[\s-]+") + r"(?![A-Za-z]|-[A-Za-z])", body, re.IGNORECASE))
    if len(ans) >= 2 and re.fullmatch(r"[A-Za-z]+", ans):
        joined = re.sub(r"(?<=[A-Za-z])[-.·–](?=[A-Za-z])", "", body)
        if re.search(rf"(?<![A-Za-z]){ans}(?![A-Za-z])", joined, re.IGNORECASE):
            return True
        return bool(re.search(r"(?<![A-Za-z'])" + r"[\s,]+".join(ans) + r"(?![A-Za-z'])", body, re.IGNORECASE))
    return False


def answer_leaks(text: Optional[str], correct_answer: Optional[str]) -> bool:
    """
    True if `text` gives away `correct_answer`. Single characters are checked too: most answers
    for 4-to-7-year-olds are one digit or one letter, which a length >= 2 rule never inspected.
    Letters are matched only where they read as the answer (quoted, or after "letter"/"starts
    with"...), and "a"/"i" never as bare words, so ordinary English is not flagged.
    """
    body = text or ""
    ans = (correct_answer or "").strip()
    if not body or not ans:
        return False
    esc = re.escape(ans)
    quoted = rf"[{_QUOTES}]?"
    explicit = re.compile(
        rf"(?:the\s+(?:correct\s+)?answer\s+is|answer's|equals|is\s+equal\s+to|=)\s*{quoted}{esc}{quoted}(?![A-Za-z0-9])",
        re.IGNORECASE,
    )
    if explicit.search(body):
        return True
    if _leaks_in_words(body, ans):
        return True
    if len(ans) >= 2:
        return bool(re.search(rf"(?<![A-Za-z0-9]){esc}(?![A-Za-z0-9])", body, re.IGNORECASE))
    if ans.isdigit():
        return bool(re.search(rf"(?<![A-Za-z0-9.]){esc}(?![A-Za-z0-9])", body))
    if ans.isalpha():
        if re.search(rf"[{_QUOTES}]{esc}[{_QUOTES}]", body, re.IGNORECASE):
            return True
        keyword = re.compile(
            rf"\b(?:letter|sound|starts?\s+with|begins?\s+with|ends?\s+with|it's|is)\s+{quoted}{esc}(?![A-Za-z0-9'])",
            re.IGNORECASE,
        )
        if keyword.search(body):
            return True
        if ans.lower() not in ("a", "i"):
            return bool(re.search(rf"(?<![A-Za-z0-9']){esc}(?![A-Za-z0-9'])", body, re.IGNORECASE))
        return False
    return ans in body


def validate_child_output(
    reply: Optional[str],
    mode: str = "HINT",
    correct_answer: Optional[str] = None,
    age_band: Optional[str] = DEFAULT_AGE_BAND,
    enforce_reading_level: bool = False,
) -> Dict[str, Any]:
    """
    Ensures tutor output is safe and age-appropriate for ages 4-9:
    - Removes external URLs, bare domains and markdown link targets
    - Softens harsh words (whole words only)
    - Prevents answer spoilers when mode == 'HINT' (single characters included)
    - Trims to the band's sentence cap, and with `enforce_reading_level` (LLM output) replaces
      text that exceeds the band's sentence length or reading grade with a safe fallback
    """
    band = normalize_age_band(age_band)
    max_sentences = _BAND_LIMITS[band][0]

    text = (reply or "").strip() or GENERIC_FALLBACK

    url_removed = False
    if _URL_RE.search(text) or _BARE_DOMAIN_RE.search(text) or _MARKDOWN_LINK_RE.search(text):
        text = _MARKDOWN_LINK_RE.sub(r"\1", text)
        text = _URL_RE.sub("", text)
        text = _BARE_DOMAIN_RE.sub("", text)
        text = re.sub(r"\s{2,}", " ", text).strip()
        url_removed = True
        if not re.search(r"[A-Za-z]", text):
            text = URL_FALLBACK

    for harsh, gentle in _HARSH_PHRASES:
        text = re.sub(rf"\b{re.escape(harsh)}\b", gentle, text, flags=re.IGNORECASE)

    spoiler_prevented = False
    if mode.upper() == "HINT" and answer_leaks(text, correct_answer):
        spoiler_prevented = True
        text = SPOILER_FALLBACK

    sentences = _split_sentences(text)
    if len(sentences) > max_sentences:
        text = " ".join(sentences[:max_sentences])

    level_ok = reading_level_ok(text, band)
    reading_level_replaced = False
    if enforce_reading_level and not level_ok:
        text = GENERIC_FALLBACK
        reading_level_replaced = True

    return {
        "text": text,
        "urlRemoved": url_removed,
        "spoilerPrevented": spoiler_prevented,
        "ageBand": band,
        "readingGrade": reading_grade(text),
        "readingLevelOk": level_ok,
        "readingLevelReplaced": reading_level_replaced,
    }
