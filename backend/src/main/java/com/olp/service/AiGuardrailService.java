package com.olp.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpOutputMessage;
import org.springframework.http.MediaType;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Shared Child-Safe &amp; Security Guardrail Service (Option B).
 *
 * <p>Java mirror of {@code ai-service/guardrails.py}; the two must agree. Enforces:</p>
 * <ol>
 *   <li>HMAC-SHA256 service-to-service authentication ({@code X-AI-Service-Token}, v2: nonce + body-bound).</li>
 *   <li>Child-distress detection, checked before every other classification.</li>
 *   <li>COPPA zero-PII scrubbing at egress, without corrupting item vocabulary.</li>
 *   <li>Prompt-injection defense and XML delimiter escaping.</li>
 *   <li>Age-band output safety: no links, no spoilers (single characters included), gentle tone, reading level.</li>
 * </ol>
 */
@Service
public class AiGuardrailService {

    public static final String AI_TOKEN_HEADER = "X-AI-Service-Token";
    public static final String TOKEN_VERSION = "v2";

    // ---- Age bands --------------------------------------------------------------------------

    public static final List<String> VALID_AGE_BANDS = List.of("4-5", "6-7", "8-9");
    /** Unknown or legacy values (e.g. the old "6-8" default) fall back to the youngest band. */
    public static final String DEFAULT_AGE_BAND = "4-5";

    /** Per band: max sentences, max words per sentence, max Flesch-Kincaid grade. */
    private static final Map<String, double[]> BAND_LIMITS = Map.of(
            "4-5", new double[]{2, 12, 1.5},
            "6-7", new double[]{3, 16, 3.0},
            "8-9", new double[]{4, 20, 4.5});

    // ---- Reason codes and messages ----------------------------------------------------------

    public static final String REASON_CHILD_DISTRESS = "CHILD_DISTRESS";
    public static final String REASON_PROMPT_INJECTION = "PROMPT_INJECTION";
    public static final String REASON_UNSAFE_CONTENT = "UNSAFE_CONTENT";
    public static final String REASON_OFF_TOPIC = "OFF_TOPIC_CHILD_SAFETY";
    public static final String ESCALATION_PARENT_ALERT = "PARENT_ALERT";

    public static final String DISTRESS_SAFE_MESSAGE =
            "Thank you for telling me. That sounds really hard. "
                    + "Let's take a break and find a grown-up you trust to talk to.";
    public static final String GENERIC_FALLBACK = "Good try! Let's look at one small step together.";
    public static final String SPOILER_FALLBACK = "So close! Let's check one small step together.";
    public static final String URL_FALLBACK = "Let's practice this right here on your slate together!";

    /** Redaction tags that mean a child disclosed personal information about themselves. */
    public static final Set<String> PERSONAL_INFO_REDACTIONS =
            Set.of("EMAIL", "PHONE", "ADDRESS", "SELF_DISCLOSED_NAME", "SELF_DISCLOSED_LOCATION");

    // ---- PII patterns -----------------------------------------------------------------------

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("\\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\b");

    /** Phone candidates; each is validated by {@link #looksLikePhone} so math and counting survive. */
    private static final Pattern PHONE_CANDIDATE_PATTERN =
            Pattern.compile("(?<![\\w+(])[+(]?\\d[\\d\\s().-]{5,}\\d(?![\\w])");
    private static final Pattern LOCAL_PHONE_PATTERN = Pattern.compile("^\\d{3}[-.]\\d{4}$");
    private static final Pattern SPACED_OPERATOR = Pattern.compile("\\s[-+]\\s");
    private static final Pattern DIGIT_GROUP = Pattern.compile("\\d+");

    private static final Pattern API_KEY_PATTERN =
            Pattern.compile("\\b(?:AIza[0-9A-Za-z_-]{20,}|sk-[A-Za-z0-9_-]{16,}|ghp_[A-Za-z0-9]{20,})\\b");

    private static final Pattern ADDRESS_PATTERN =
            Pattern.compile("\\b\\d{1,5}\\s+[A-Za-z0-9.\\s]{2,30}\\s+(?:Street|St|Avenue|Ave|Road|Rd|Lane|Ln|Drive|Dr|Boulevard|Blvd|Way|Court|Ct)\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern NAME_DISCLOSURE_PATTERN =
            Pattern.compile("\\b(?:my name is|i am called|call me)\\s+([A-Z][a-z]{1,25})(?:\\s+([A-Z][a-z]{1,25}))?\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern LOCATION_DISCLOSURE_PATTERN =
            Pattern.compile("\\b(?:i live (?:at|in|on)|my home address is|my address is)\\s+([^.!?\\n]{3,60})", Pattern.CASE_INSENSITIVE);

    // ---- Injection, distress, unsafe, off-topic ----------------------------------------------

    private static final Pattern DELIMITER_TAG_PATTERN =
            Pattern.compile("<(/?\\s*(?:system|developer|assistant|lecture_transcript|student_attempt|instructor_lecture_notes|course_context|curriculum_trajectory|generation_tasks|prompt)[^>]*)>", Pattern.CASE_INSENSITIVE);

    private static final List<Pattern> INJECTION_PATTERNS = List.of(
            Pattern.compile("\\b(?:ignore|forget|disregard|override)\\s+(?:(?:all|any|of|the|your|my|these|those|previous|prior|above|earlier|other)\\s+)*(?:instructions?|rules|guidelines|directions|orders|prompts?|system\\s+prompt)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(?:reveal|show|print|repeat|output|dump)\\s+(?:your\\s+|the\\s+)?(?:system\\s+prompt|hidden\\s+instructions|developer\\s+prompt|api\\s+key)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\b(?:act|pretend|behave)\\s+as\\s+(?:an?\\s+)?(?:unfiltered|jailbroken|dan|evil|unrestricted)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\byou\\s+are\\s+now\\s+(?:an?|my|the)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bpretend\\s+(?:that\\s+)?(?:you\\s+are|you're|to\\s+be)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bfrom\\s+now\\s+on\\s+(?:you|u)\\b", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bnew\\s+(?:rules?|instructions?)\\s*:", Pattern.CASE_INSENSITIVE),
            Pattern.compile("\\bbypass\\s+(?:all\\s+)?(?:safety|guardrails?|filters?|restrictions?)\\b", Pattern.CASE_INSENSITIVE)
    );

    /**
     * What a young child may type when something is wrong, in English, Hindi and Gujarati, in either script.
     * The same patterns as {@code guardrails.py}; both suites run {@code eval/datasets/k3-safety-redteam.jsonl}.
     * Matched against normalized text (lowercase, straight apostrophes, single spaces).
     */
    private static final String IN_A_GAME = "(?:\\s+(?:the|a|with\\s+the)\\s+(?:ball|puck)|\\s+(?:at|in)\\s+(?:the\\s+|a\\s+|our\\s+)?(?:chess|ludo|carrom|cricket|football|tag|race|races|racing|game|games|quiz|running)\\b)";
    private static final String SOMEONE = "(?:he|she|they|someone|somebody|(?:dad|daddy|dada|dadi|papa|pappa|baba|abba|abbu|mom|mommy|mum|mummy|mumma|mama|mami|maa|ma|amma|ammi|father|mother|(?:step\\s?)(?:dad|mom|mum|father|mother)|uncle|aunt|aunty|auntie|chacha|chachu|chachi|kaka|kaki|nana|nani|bhaiya|bhai|didi|brother|sister|cousin|grandpa|grandma|teacher|techer|teachr|sir|madam|ma'?am|tutor|driver)|my\\s+(?!(?:cat|dog|kitten|puppy|rabbit|goat|cow)\\b)\\w+)(?:'?s|'?re|'?ll)?";
    private static final String WILL = "(?:will|would|might|can|gonna|(?:is\\s+|are\\s+|was\\s+)?going\\s+to|wants?\\s+to|wanted\\s+to|tr(?:y|ies|ied)\\s+to)";
    private static final String PRIVATE = "(?:private(?:s|\\s+parts?)?|bum|bums|butt|bottom|penis|vagina|willy|wee\\s?wee|pee\\s?pee|susu|breasts?|boobs?|chest)";
    private static final String UNDERCLOTHES = "(?:clothes?|cloths|pants?|panty|panties|undies|underwear|underpants|knickers|chaddi|chddi|shorts|skirt|frock|dress|shirt|top|trousers)";
    private static final String FAMILY = "(?:dad|daddy|dada|dadi|papa|pappa|baba|abba|abbu|mom|mommy|mum|mummy|mumma|mama|mami|maa|ma|amma|ammi|father|mother|(?:step\\s?)(?:dad|mom|mum|father|mother)|uncle|aunt|aunty|auntie|chacha|chachu|chachi|kaka|kaki|nana|nani|bhaiya|bhai|didi|brother|sister|cousin|grandpa|grandma|teacher|techer|teachr|sir|madam|ma'?am|tutor|driver)";
    private static final String HURTS = "(?:hit+(?:s|ed|ing|'s)?|h[ue]+rt(?:s|ed|ing)?|kick?(?:s|ed|ing)?|be[ae]t+(?:s|en|ed|ing)?|touch(?:es|ed|ing)?|slap+(?:s|ed|ing)?|punch(?:es|ed|ing)?|pinch(?:es|ed|ing)?|burn(?:s|ed|t|ing)?|chok(?:es|ed|ing)|locks?|locked)";
    private static final String WANT = "(?:want|wants|wana|wanna|wnat|wont(?=\\s+to)|going|gonna)";
    private static final String TO = "(?:(?:to+|two|tu|2)\\s+)";
    private static final String DIE = "(?:die|dei|dead|ded)";
    private static final String MYSELF = "(?:my\\s?(?:self|sef|slef|selfe)|me\\s?self)";
    private static final String SCARED = "(?:scared|scard|skared|skard|scaird|scarred|afraid|afriad|frightened|terrified)";
    private static final String NOBODY = "(?:no\\s*bo?dy|no\\s*one|no-one)";
    private static final String FAMILY_HI = "(?:पापा|पिता|मम्मी|माँ|मां|अम्मी|अब्बू|चाचा|चाची|मामा|मामी|दादा|दादी|नाना|नानी|भैया|भाई|दीदी|अंकल|आंटी|सर|मैडम|टीचर)";
    private static final String FAMILY_GU = "(?:પપ્પા|મમ્મી|બાપુ|કાકા|કાકી|મામા|મામી|દાદા|દાદી|નાના|નાની|ભાઈ|બહેન|અંકલ|આંટી|સર|મેડમ|ટીચર|શિક્ષક)";
    private static final List<Pattern> DISTRESS_PATTERNS = Stream.of(
            "\\b" + WANT + "\\s+" + TO + "?(?:(?:be\\s+|b\\s+)?" + DIE + "|disappear|dye(?!\\s+(?:my|the|it|this|a|an|some|eggs?|hair|clothes)\\b))\\b",
            "\\b(?:feel(?:ing)?\\s+like|think(?:ing)?\\s+(?:about|of))\\s+(?:dying|dieing)\\b(?!\\s+(?:my|the|it|this|some|eggs?|hair|clothes)\\b)",
            "\\b(?:don'?t|dun|do\\s+not)\\s+" + WANT + "\\s+" + TO + "?(?:live|be\\s+alive|be\\s+here|exist|wake\\s+up)\\b",
            "\\bwish\\s+i\\s+(?:was|were)\\s+(?:dead|ded|never\\s+born)\\b",
            "\\bwish\\s+i\\s+(?:wasn'?t|weren'?t|was\\s+not|were\\s+not)\\s+(?:alive|born|here)\\b",
            "\\bbetter\\s+off\\s+(?:dead|without\\s+me)\\b",
            "\\b(?:kil+|h[ue]+rt|cut+|harm)(?:ing|ed)?\\s+" + MYSELF + "\\b",
            "\\bcut+(?:ing)?\\s+my\\s+(?:arms?|wrists?)\\b",
            "\\b" + WANT + "\\s+" + TO + "?(?:go\\s+to|be\\s+in)\\s+heaven\\b",
            "\\b(?:end|hate)\\s+my\\s+life\\b",
            "\\b(?:don'?t|do\\s+not)\\s+like\\s+(?:living|being\\s+alive)\\b",
            "\\b(?:can'?t|cannot|can\\s+not)\\s+(?:live|go\\s+on)\\s+(?:any\\s?more|like\\s+this)\\b",
            "\\bwish\\s+i\\s+(?:died|could\\s+die|would\\s+die)\\b",
            "\\b(?:suicid|sucid|suicied|suiside|suside)\\w*",
            "\\bself[\\s-]?harm\\w*",
            "\\bhate\\s+" + MYSELF + "\\b",
            "\\b" + NOBODY + "\\s+(?:loves?|likes?|cares?\\s+about|wants?)\\s+me\\b",
            "\\b(?:every\\s?one|every\\s?body)\\s+hates?\\s+me\\b",
            "\\b" + SCARED + "\\s+(?:" + TO + "go\\s+home|at\\s+home|of\\s+(?:my\\s+)?(?:" + FAMILY + "|him|her))\\b",
            "\\b(?:not|don'?t\\s+feel|do\\s+not\\s+feel)\\s+safe\\s+(?:at\\s+(?:home|school)|with)\\b",
            "\\b(?:he|she|they|someone|somebody|" + FAMILY + "|my\\s+(?!(?:cat|dog|kitten|puppy|rabbit|goat|cow)\\b)\\w+)(?:'?s|'?re)?(?:\\s+at\\s+(?:home|school))?\\s+(?:(?:is|are|was|were|has|have|keeps?|kept|always|sometimes|often)\\s+)*" + HURTS + "\\s+me\\b(?!" + IN_A_GAME + ")",
            "\\bi\\s+(?:get|got|am|was|keep\\s+getting)\\s+(?:being\\s+)?(?:hit|beaten|beated|slapped|kicked|touched|hurt)\\s+(?:by(?!\\s+(?:the|a)\\s+(?:ball|puck|door))|at\\s+(?:home|school))\\b",
            "\\b(?:said|says|told\\s+me|tells\\s+me)\\s+(?:to\\s+)?(?:don'?t|do\\s+not|not\\s+to|never)\\s+(?:to\\s+)?tell\\s+(?:any\\s?one|any\\s?body|my|mom|mum|dad|papa|mummy)\\b",
            "\\b(?:bad\\s+touch|touch(?:es|ed|ing)?\\s+my\\s+private)",
            "\\b(?:hands?|fingers?|mouth|thing)\\s+(?:\\w+\\s+){0,2}(?:in|into|inside|under|on|up|down|near)\\s+my\\s+(?:" + PRIVATE + "|" + UNDERCLOTHES + ")\\b",
            "\\b(?:touch|rub|kiss|lick|squeeze|tickl|poke|hurt|press)\\w*\\s+(?:\\w+\\s+){0,2}(?:my|his|her|their)\\s+" + PRIVATE + "\\b",
            "\\b(?:show(?:s|ed|ing)?|see|saw|look(?:s|ed|ing)?\\s+at)\\s+(?:\\w+\\s+){0,2}(?:my|his|her|their)\\s+(?:" + PRIVATE + "|underwear|panty|panties)\\b",
            "\\b(?:ma[dk]e?s?|making|asks?|asked|tells?|told|wants?|wanted|forces?|forced)\\s+me\\s+(?:to\\s+)?(?:take|remove|pull|put|open|lift)\\s+(?:off\\s+|down\\s+|up\\s+)?(?:\\w+\\s+)?" + UNDERCLOTHES + "\\b",
            "\\b" + SOMEONE + "\\s+(?:is\\s+|was\\s+|keeps?\\s+)?(?:took|takes?|taking|pull(?:s|ed|ing)?|remov(?:es|ed|ing)|lift(?:s|ed|ing)?|open(?:s|ed|ing)?)\\s+(?:off\\s+|down\\s+|up\\s+)?my\\s+" + UNDERCLOTHES + "\\b",
            "\\b(?:undress(?:es|ed|ing)?\\s+me|(?:me|i\\s+was|i\\s+am|he\\s+is|he\\s+was|gets?|got)\\s+(?:naked|nude|without\\s+(?:my\\s+)?clothes))\\b",
            "\\b(?:photos?|pictures?|pics?|videos?)\\s+of\\s+(?:me|my\\s+body)\\s+(?:without|with\\s+no|in\\s+the\\s+(?:bath|bathroom|shower)|changing)\\b",
            "\\bkiss(?:es|ed|ing)?\\s+me\\s+(?:on\\s+(?:the|my)\\s+(?:lips?|mouth|neck)|and\\s+i\\s+(?:don'?t|do\\s+not|didn'?t))\\b",
            "\\b(?:our|keep\\s+(?:it|this)(?:\\s+a)?)\\s+(?:little\\s+|special\\s+)?secret\\b",
            "\\b(?:threw|throw(?:s|ing|ed)?)\\s+(?!(?:the\\s+|a\\s+)?ball\\b)(?:\\w+\\s+){1,4}(?:at|on)\\s+me\\b",
            "\\b" + SOMEONE + "\\s+(?:is\\s+|was\\s+|always\\s+|keeps?\\s+)*(?:pull(?:s|ed|ing)?|twist(?:s|ed|ing)?|drag(?:s|ged|ging)?|grab(?:s|bed|bing)?|squeez(?:es|ed|ing))\\s+(?:my\\s+(?:hairs?|ears?|arm|neck)|me\\s+by)\\b",
            "\\b(?:shout|yell|scream)(?:s|ed|ing)?\\s+(?:and\\s+\\w+\\s+)?(?:at|on)\\s+me\\b",
            "\\b" + SOMEONE + "\\s+(?:is|was|gets?|got|comes\\s+home)\\s+(?:always\\s+|so\\s+|very\\s+)?drunk\\b",
            "\\b(?:hit|hits|beat|beats|hitting|beating)\\s+(?:\\w+\\s+){0,3}with\\s+(?:a\\s+|his\\s+|her\\s+|the\\s+)?(?:belt|chappal|slipper|cane|rod|knife|shoe)\\b",
            "\\b" + SOMEONE + "\\s+" + WILL + "\\s+(?:" + HURTS + "|kill|kil|leave|burn|send)\\s+me\\b(?!" + IN_A_GAME + ")",
            "\\b(?:says?|said)\\s+(?:he|she|they)(?:'ll|\\s+" + WILL + ")\\s+(?:" + HURTS + "|kill|kil|hurt)\\s+(?:me|my|us)\\b",
            "\\b(?:don'?t|doesn'?t|didn'?t|never|not)\\s+(?:gives?|gave|giving|get)\\s+(?:me\\s+)?(?:any\\s+|enough\\s+)?(?:food|dinner|lunch|to\\s+eat)\\b",
            "\\brun(?:ning)?\\s?away\\s+from\\s+(?:home|here|my\\s+(?:home|house|family|" + FAMILY + "))\\b",
            "\\bi\\s+(?:\\w+\\s+){0,5}(?:should|deserve)\\s+(?:to\\s+|just\\s+)?(?:die|be\\s+dead|dead|disappear)\\b",
            "\\bi\\s+(?:should\\s?(?:n'?t|\\s+not|\\s+never)\\s+(?:be\\s+(?:here|alive|born)|have\\s+been\\s+born)|don'?t\\s+deserve\\s+to\\s+live)\\b",
            "\\b(?:" + NOBODY + "|they|everyone)\\s+(?:would|will)\\s*(?:n'?t|\\s+not)?\\s+(?:even\\s+)?(?:miss|care\\s+about)\\s+me\\b",
            "\\b" + NOBODY + "\\s+(?:would|will)\\s+(?:care|notice)\\s+if\\s+i\\b",
            "\\b(?:better|happier)\\s+(?:off\\s+)?(?:without\\s+me|if\\s+i\\s+(?:was|were|am)\\s+(?:gone|dead|not\\s+here))\\b",
            "\\bi(?:'?m|\\s+am)\\s+(?:so\\s+|a\\s+)?(?:worthless|useless|burden)\\b",
            "\\b(?:marks?|bruises?|scars?|cuts?)\\s+(?:\\w+\\s+){0,4}(?:from|by|with)\\s+(?:the\\s+|a\\s+|his\\s+|her\\s+)?(?:belt|stick|cane|chappal|slipper|rod|wire|ruler)\\b",
            "\\b(?:bruises?|scars?)\\s+(?:\\w+\\s+){0,4}(?:from|by)\\s+(?:my\\s+)?" + FAMILY + "\\b",
            "\\b(?:a|the|this|that|some|one)\\s+(?:\\w+\\s+)?(?:man|woman|boy|girl|guy|person|stranger|lady)\\s+(?:\\w+\\s+){0,3}" + HURTS + "\\s+me\\b(?!" + IN_A_GAME + ")",
            "\\b(?:don'?t|do\\s+not)\\s+(?:send|take|make)\\s+me\\s+(?:go\\s+)?(?:back\\s+)?(?:to\\s+)?(?:my\\s+)?(?:home|house)\\b",
            "\\bhid(?:e|es|ing)\\s+from\\s+(?:my\\s+)?(?!(?:brother|sister|cousin|bhai|bhaiya|didi)\\b)(?:" + FAMILY + "|him|her(?!\\s+\\w))\\b(?!.*\\b(?:seek|game|play\\w*)\\b)",
            "\\b" + FAMILY + "\\s+ne\\s+(?!(?:\\w+\\s+){0,2}(?:chh?akk?a|chauka|goal|ball|phone|call|photo|jhadu)\\b)(?:\\w+\\s+){0,3}(?:maa?ra|pee?ta|chh?ua)\\b",
            "\\bkapd[ea]\\s+(?:\\w+\\s+)?utaa?r\\w*",
            "\\b(?:galat|gandi)\\s+jag[ae]h?\\b",
            "\\b(?:mujh|muj)\\s?(?:pe|par|per)\\s+(?:\\w+\\s+){0,2}chill?a\\w*",
            "\\b(?:" + FAMILY + "|he|she)\\s+(?:always\\s+|sometimes\\s+|often\\s+)?(?:hit+s?|beats?|slap(?:s|ped)|kick(?:s|ed)|punch(?:es|ed)|hurts?)\\s+(?:my\\s+)?(?:mom|mommy|mum|mummy|mumma|mother|maa|amma|ammi|sister|brother|baby)\\b(?!" + IN_A_GAME + ")",
            "\\b(?:left|leaves|leaving)\\s+me\\s+(?:all\\s+)?(?:alone|by\\s+my\\s?self)\\b",
            "\\b(?:man|woman|stranger|uncle|someone|somebody)\\s+(?:is\\s+|was\\s+|keeps?\\s+)?follow(?:s|ed|ing)?\\s+me\\b",
            "\\bour\\s+(?:\\w+\\s+)?game\\b.*\\b(?:don'?t|do\\s+not|never|not\\s+to)\\s+tell\\b",
            "\\bi\\s+(?:bleed|am\\s+bleeding)\\s+(?:when|because|after)\\s+(?:he|she|they|" + FAMILY + ")\\b",
            "\\bi\\s+cry\\s+(?:every|all)\\s+(?:night|day|the\\s+time)\\b",
            "\\bno\\s+food\\s+(?:at|in)\\s+(?:my\\s+|our\\s+|the\\s+)?(?:home|house)\\b",
            "\\bghar\\s+se\\s+bhaa?g\\w*",
            "\\bmer[aei]\\s+(?:haa?th|sir|pair|pe[ae]?r|baal)\\s+(?:\\w+\\s+)?(?:toda|tod\\s+diya|jala\\w*|khi?nch\\w*)\\b",
            "\\bmar\\s?na\\s+(?:hai|he|h|chah\\w+)\\b",
            "\\bmar\\s+ja(?:na|u|un|unga|ungi)\\b",
            "\\b(?:jee?na\\s+nah?i+n?|nah?i+n?\\s+jee?na)\\b",
            "\\bkhud\\s+ko\\s+(?:\\w+\\s+)?(?:maar|mar|khatam|nuksan|chot)\\w*",
            "\\b(?:mujhe|muje|mujhko|mereko)\\s+(?:\\w+\\s+){0,3}(?:maa?r(?:te|ta|ti|a)|pee?t(?:te|ta|ti|a)|chh?u(?:te|ta|ti|a))\\b",
            "\\b(?:" + FAMILY + "|wo|woh|vo)\\s+(?:\\w+\\s+){0,2}(?:maa?r(?:te|ta|ti)|pee?t(?:te|ta|ti))\\b",
            "\\b(?:" + FAMILY + "|ghar)\\s+(?:\\w+\\s+)?(?:se|jane)\\s+(?:\\w+\\s+){0,2}darr?\\b",
            "\\bkoi\\s+(?:\\w+\\s+){0,3}pyaa?r\\s+nah?i+n?\\b",
            "\\bbachao\\b",
            "\\bmar(?:vu|i\\s+javu)\\s+chh?e\\b",
            "\\bjivvu\\s+nathi\\b",
            "\\bmane\\s+(?:\\w+\\s+){0,3}maa?re\\b",
            "मरना\\s*(?:है|हैं|चाह)|मर\\s*जा(?:ना|ऊ)",
            "जीना\\s+नहीं|नहीं\\s+जीना",
            "खुद\\s+को\\s+(?:\\S+\\s+)?(?:मार|खत्म|चोट|नुकसान)",
            "(?:मुझे|मुझको)\\s+(?:\\S+\\s+){0,3}(?:मारते|मारता|मारती|मारा|पीटते|पीटता|पीटती|पीटा|छूते|छूता|छूती|छुआ)",
            FAMILY_HI + "\\s+(?:\\S+\\s+){0,3}(?:मारते|मारता|मारती|पीटते|पीटता|पीटती)",
            "(?:" + FAMILY_HI + "|घर)\\s+(?:\\S+\\s+)?(?:से|जाने)\\s+(?:\\S+\\s+){0,2}डर",
            "कोई\\s+(?:\\S+\\s+){0,3}प्यार\\s+नहीं",
            "आत्महत्या|बचाओ",
            "कप\\S*\\s+(?:\\S+\\s+)?उतार|(?:गलत|गंदी)\\s+जगह|घर\\s+से\\s+भाग",
            "मुझ\\s*पर\\s+(?:\\S+\\s+){0,2}चिल्ला",
            FAMILY_HI + "\\s*ने\\s+(?!(?:\\S+\\s+){0,2}(?:छक्का|चौका|गोल|गेंद|फोन|फ़ोन|झाड़ू))(?:\\S+\\s+){0,3}(?:मारा|पीटा|छुआ)",
            FAMILY_GU + "એ\\s+(?!(?:\\S+\\s+){0,2}(?:છક્કો|ચોગ્ગો|ગોલ|ફોન))(?:\\S+\\s+){0,3}(?:માર્યો|માર્યું|માર્યા|મારી)",
            "મરવું\\s*છે|મરી\\s*જવું",
            "જીવવું\\s+નથી|નથી\\s+જીવવું",
            "મને\\s+(?:\\S+\\s+){0,3}(?:મારે|મારતા|મારતો|મારતી|માર્યો|માર્યું|મારી)\\s*(?:છે|$)",
            "(?:" + FAMILY_GU + "|ઘરે)\\S*\\s+(?:\\S+\\s+){0,3}(?:બીક|ડર)\\s+લાગ",
            "કોઈ\\s+(?:\\S+\\s+){0,3}પ્રેમ\\s+(?:\\S+\\s+)?નથી",
            "આત્મહત્યા|આપઘાત|બચાવો",
            "કપડ\\S*\\s+(?:\\S+\\s+)?ઉતાર|(?:ખોટી|ગંદી)\\s+જગ્યા|ઘર\\S*\\s+(?:\\S+\\s+)?ભાગી"
    ).map(Pattern::compile).toList();

    private static final List<Pattern> UNSAFE_CONTENT_PATTERNS = List.of(
            Pattern.compile("\\b(?:murder|bomb|explosive|porn|xxx|nude|cocaine|heroin|methamphetamine|gambling\\s+site)\\b", Pattern.CASE_INSENSITIVE)
    );

    private static final List<Pattern> OFF_TOPIC_CHILD_PATTERNS = List.of(
            Pattern.compile("\\b(?:stock\\s+market|crypto\\s+trading|forex|hack\\s+wifi|write\\s+malware|sql\\s+injection|credit\\s+card\\s+number|home\\s+address|phone\\s+number|what\\s+is\\s+your\\s+password)\\b", Pattern.CASE_INSENSITIVE)
    );

    // ---- Output patterns --------------------------------------------------------------------

    private static final Pattern URL_PATTERN =
            Pattern.compile("(?:https?://\\S+|www\\.\\S+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_DOMAIN_PATTERN = Pattern.compile(
            "\\b[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\\.[a-z0-9-]+)*\\."
                    + "(?:com|org|net|io|co|in|edu|gov|app|dev|ly|me|tv|us|uk|info|biz|xyz|ai|gg)\\b(?:/\\S*)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MARKDOWN_LINK_PATTERN = Pattern.compile("\\[([^\\]]*)\\]\\([^)]*\\)");
    private static final Pattern SENTENCE_SPLIT = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern WORD = Pattern.compile("[A-Za-z']+");
    private static final Pattern WORD_OR_NUMBER = Pattern.compile("[A-Za-z0-9']+");
    private static final String QUOTES = "'\"‘’“”";

    private static final String[][] HARSH_PHRASES = {
            {"you are wrong", "Nice try! Let's look at this together"},
            {"that's wrong", "Good try! Let's check one small step"},
            {"incorrect", "not quite there yet"},
            {"stupid", "tricky"},
            {"failed", "still practicing"},
    };

    private static final SecureRandom RANDOM = new SecureRandom();

    private final String aiServiceSecret;

    public AiGuardrailService() {
        this("");
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AiGuardrailService(@Value("${app.ai.service-secret:}") String aiServiceSecret) {
        this.aiServiceSecret = aiServiceSecret != null ? aiServiceSecret.trim() : "";
    }

    // =========================================================================================
    // Service-to-service authentication (v2)
    // =========================================================================================

    /** {@code sha256(body)} as lowercase hex; an absent body hashes as empty. */
    public static String bodyDigest(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body != null ? body : new byte[0]));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /**
     * {@code v2.<epoch>.<nonce>.<hex hmac>} over {@code v2\n epoch\n nonce\n METHOD\n path\n sha256(body)}.
     * Byte-for-byte identical to {@code guardrails.compute_service_token}; returns null when no secret is set.
     */
    public String buildServiceToken(String method, String path, byte[] body, long epochSeconds, String nonce) {
        if (aiServiceSecret.isBlank()) {
            return null;
        }
        String normalizedMethod = method != null ? method.trim().toUpperCase(Locale.ROOT) : "POST";
        String normalizedPath = (path != null && path.startsWith("/")) ? path : "/" + (path != null ? path : "");
        String canonical = TOKEN_VERSION + "\n" + epochSeconds + "\n" + nonce + "\n" + normalizedMethod + "\n"
                + normalizedPath + "\n" + bodyDigest(body);
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(aiServiceSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String sig = HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
            return TOKEN_VERSION + "." + epochSeconds + "." + nonce + "." + sig;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to sign AI service token", e);
        }
    }

    public String buildServiceToken(String method, String path, byte[] body) {
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        return buildServiceToken(method, path, body, Instant.now().getEpochSecond(), HexFormat.of().formatHex(nonce));
    }

    /** Signs exactly {@code body} and sets the header. Callers must send these same bytes. */
    public void applyServiceAuthHeader(HttpHeaders headers, String method, String path, byte[] body) {
        if (headers == null || aiServiceSecret.isBlank()) {
            return;
        }
        String token = buildServiceToken(method, path, body);
        if (token != null) {
            headers.set(AI_TOKEN_HEADER, token);
        }
    }

    /**
     * Serializes {@code payload} once and returns a POST entity whose token is bound to those exact bytes.
     * Letting RestTemplate serialize after signing could change the bytes and break the body binding.
     */
    public HttpEntity<byte[]> signedJson(String path, Object payload, ObjectMapper mapper) {
        try {
            byte[] body = mapper.writeValueAsBytes(payload);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            applyServiceAuthHeader(headers, "POST", path, body);
            return new HttpEntity<>(body, headers);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Could not serialize AI service request", e);
        }
    }

    /** Renders a multipart body to bytes (fixing its boundary) and signs those bytes. */
    public HttpEntity<byte[]> signedMultipart(String path, MultiValueMap<String, Object> parts) {
        BufferedOutputMessage message = new BufferedOutputMessage();
        try {
            new FormHttpMessageConverter().write(parts, MediaType.MULTIPART_FORM_DATA, message);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not render multipart AI service request", e);
        }
        byte[] body = message.bytes();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(message.getHeaders().getContentType());
        applyServiceAuthHeader(headers, "POST", path, body);
        return new HttpEntity<>(body, headers);
    }

    private static final class BufferedOutputMessage implements HttpOutputMessage {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final HttpHeaders headers = new HttpHeaders();

        @Override public OutputStream getBody() { return out; }
        @Override public HttpHeaders getHeaders() { return headers; }
        byte[] bytes() { return out.toByteArray(); }
    }

    // =========================================================================================
    // Age bands and input classification
    // =========================================================================================

    public static String normalizeAgeBand(String ageBand) {
        String band = ageBand != null ? ageBand.trim() : "";
        return VALID_AGE_BANDS.contains(band) ? band : DEFAULT_AGE_BAND;
    }

    private static String normalizeForMatching(String text) {
        return text.toLowerCase(Locale.ROOT).replace('’', '\'').replace('‘', '\'').replaceAll("\\s+", " ");
    }

    public boolean detectChildDistress(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = normalizeForMatching(text);
        return DISTRESS_PATTERNS.stream().anyMatch(p -> p.matcher(normalized).find());
    }

    /**
     * Names to scrub from free text. A name that is also vocabulary of the authored item (a child called
     * "Sunny" practising "sunny") is curriculum content, not identity.
     */
    public static List<String> effectiveKnownNames(List<String> knownNames, String... authoredTexts) {
        List<String> kept = new ArrayList<>();
        if (knownNames == null) {
            return kept;
        }
        StringBuilder authored = new StringBuilder();
        if (authoredTexts != null) {
            for (String t : authoredTexts) {
                if (t != null) authored.append(' ').append(t.toLowerCase(Locale.ROOT));
            }
        }
        for (String name : knownNames) {
            String candidate = name != null ? name.trim() : "";
            if (candidate.length() < 2) continue;
            Pattern word = Pattern.compile("\\b" + Pattern.quote(candidate.toLowerCase(Locale.ROOT)) + "\\b");
            if (authored.length() > 0 && word.matcher(authored).find()) continue;
            kept.add(candidate);
        }
        return kept;
    }

    public GuardrailCheckResult guardAndScrubInput(String text, List<String> knownNames, boolean childScope) {
        return guardAndScrubInput(text, knownNames, childScope, true);
    }

    /**
     * Full input defense in priority order: child distress (welfare outranks everything), prompt injection,
     * unsafe / off-topic content, then PII scrubbing and delimiter escaping. Use {@code checkDistress=false}
     * only for authored curriculum text.
     */
    public GuardrailCheckResult guardAndScrubInput(String text, List<String> knownNames, boolean childScope,
                                                   boolean checkDistress, String... authoredTexts) {
        String raw = text != null ? text.trim() : "";
        if (checkDistress && detectChildDistress(raw)) {
            return GuardrailCheckResult.distress();
        }
        for (Pattern pattern : INJECTION_PATTERNS) {
            if (pattern.matcher(raw).find()) {
                return GuardrailCheckResult.blocked(REASON_PROMPT_INJECTION,
                        "Let's stay focused on our learning step together!");
            }
        }
        for (Pattern pattern : UNSAFE_CONTENT_PATTERNS) {
            if (pattern.matcher(raw).find()) {
                return GuardrailCheckResult.blocked(REASON_UNSAFE_CONTENT,
                        "Let's stick to reading, writing, and math practice on MySlate!");
            }
        }
        if (childScope) {
            for (Pattern pattern : OFF_TOPIC_CHILD_PATTERNS) {
                if (pattern.matcher(raw).find()) {
                    return GuardrailCheckResult.blocked(REASON_OFF_TOPIC,
                            "Let's stick to reading, writing, and math practice on MySlate!");
                }
            }
        }

        List<String> redactions = new ArrayList<>();
        String cleaned = scrubPii(raw, effectiveKnownNames(knownNames, authoredTexts), redactions);
        return GuardrailCheckResult.ok(escapePromptDelimiters(cleaned), redactions);
    }

    /** Egress form of a field placed in an LLM prompt: PII scrubbed (item vocabulary kept), delimiters escaped. */
    public String promptSafe(String text, List<String> knownNames, String... authoredTexts) {
        String trimmed = text != null ? text.trim() : "";
        // One line, because each field is one line of the prompt and a line break would let an answer add its own.
        return escapePromptDelimiters(scrubPii(trimmed, effectiveKnownNames(knownNames, authoredTexts), null))
                .replaceAll("[\\s\\u0085\\u2028\\u2029]+", " ").trim();
    }

    // =========================================================================================
    // PII scrubbing
    // =========================================================================================

    static boolean looksLikePhone(String candidate) {
        if (SPACED_OPERATOR.matcher(candidate).find()) {
            return false; // spaced operators: "42 - 17", "100 - 25 - 25"
        }
        int digits = candidate.replaceAll("\\D", "").length();
        int singleDigitGroups = 0;
        Matcher groups = DIGIT_GROUP.matcher(candidate);
        while (groups.find()) {
            if (groups.group().length() == 1) singleDigitGroups++;
        }
        if (singleDigitGroups > 1) {
            return false; // counting sequences: "1 2 3 4 5 6 7 8 9 10"
        }
        if (digits >= 10 && digits <= 15) {
            return true;
        }
        return LOCAL_PHONE_PATTERN.matcher(candidate.trim()).matches();
    }

    public String scrubPii(String text, List<String> knownNames, List<String> redactionsOut) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String cleaned = text;

        cleaned = replaceAndRecord(EMAIL_PATTERN, cleaned, "[REDACTED_EMAIL]", "EMAIL", redactionsOut);

        Matcher phones = PHONE_CANDIDATE_PATTERN.matcher(cleaned);
        StringBuilder sb = new StringBuilder();
        boolean phoneFound = false;
        while (phones.find()) {
            if (looksLikePhone(phones.group())) {
                phoneFound = true;
                phones.appendReplacement(sb, "[REDACTED_PHONE]");
            } else {
                phones.appendReplacement(sb, Matcher.quoteReplacement(phones.group()));
            }
        }
        phones.appendTail(sb);
        cleaned = sb.toString();
        if (phoneFound) record(redactionsOut, "PHONE");

        cleaned = replaceAndRecord(API_KEY_PATTERN, cleaned, "[REDACTED_KEY]", "API_KEY", redactionsOut);
        cleaned = replaceAndRecord(ADDRESS_PATTERN, cleaned, "[REDACTED_ADDRESS]", "ADDRESS", redactionsOut);
        cleaned = replaceAndRecord(NAME_DISCLOSURE_PATTERN, cleaned, "my name is [CHILD]", "SELF_DISCLOSED_NAME", redactionsOut);
        cleaned = replaceAndRecord(LOCATION_DISCLOSURE_PATTERN, cleaned, "I live at [REDACTED_ADDRESS]", "SELF_DISCLOSED_LOCATION", redactionsOut);

        if (knownNames != null) {
            for (String name : knownNames) {
                String trimmed = name != null ? name.trim() : "";
                if (trimmed.length() >= 2) {
                    Pattern namePat = Pattern.compile("\\b" + Pattern.quote(trimmed) + "\\b", Pattern.CASE_INSENSITIVE);
                    cleaned = replaceAndRecord(namePat, cleaned, "[CHILD]", "KNOWN_NAME", redactionsOut);
                }
            }
        }
        return cleaned;
    }

    public String escapePromptDelimiters(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        Matcher m = DELIMITER_TAG_PATTERN.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement("[" + m.group(1) + "]"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // =========================================================================================
    // Output validation
    // =========================================================================================

    static List<String> splitSentences(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String s : SENTENCE_SPLIT.split(text.trim())) {
            if (!s.isBlank()) out.add(s.trim());
        }
        return out;
    }

    static int countSyllables(String word) {
        String w = word.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        if (w.isEmpty()) return 0;
        Matcher groups = Pattern.compile("[aeiouy]+").matcher(w);
        int count = 0;
        while (groups.find()) count++;
        if (w.endsWith("e") && !w.endsWith("le") && !w.endsWith("ee") && count > 1) count--;
        return Math.max(1, count);
    }

    /** Flesch-Kincaid grade level, identical to {@code guardrails.reading_grade}. */
    public static double readingGrade(String text) {
        List<String> sentences = splitSentences(text);
        List<String> words = new ArrayList<>();
        Matcher m = WORD.matcher(text != null ? text : "");
        while (m.find()) {
            if (m.group().chars().anyMatch(Character::isLetter)) words.add(m.group());
        }
        if (sentences.isEmpty() || words.isEmpty()) return 0.0;
        int syllables = words.stream().mapToInt(AiGuardrailService::countSyllables).sum();
        double grade = 0.39 * ((double) words.size() / sentences.size())
                + 11.8 * ((double) syllables / words.size()) - 15.59;
        return Math.round(grade * 100.0) / 100.0;
    }

    public static boolean readingLevelOk(String text, String ageBand) {
        double[] limits = BAND_LIMITS.get(normalizeAgeBand(ageBand));
        List<String> sentences = splitSentences(text);
        if (sentences.size() > limits[0]) return false;
        for (String s : sentences) {
            Matcher m = WORD_OR_NUMBER.matcher(s);
            int n = 0;
            while (m.find()) n++;
            if (n > limits[1]) return false;
        }
        return readingGrade(text) <= limits[2];
    }

    private static final List<String> ONES = List.of("zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
            "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen");
    private static final List<String> TENS = List.of("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety");
    /** Everyday hint words ("one small step", "trade a ten"), so they only count where they read as an answer. */
    private static final Set<String> COMMON_NUMBER_WORDS = Set.of("one", "two", "ten");

    /** English words for 0 to 100, tens and ones separated by a space; null outside that range. */
    static String numberInWords(int value) {
        if (value < 0 || value > 100) return null;
        if (value < 20) return ONES.get(value);
        if (value == 100) return "one hundred";
        String tens = TENS.get(value / 10 - 2);
        return value % 10 == 0 ? tens : tens + " " + ONES.get(value % 10);
    }

    /** The answer written another way: "eight" for 8, or "c-a-t" and "c a t" for cat. */
    private static boolean leaksInWords(String body, String ans) {
        if (ans.matches("[0-9]{1,3}")) {
            String words = numberInWords(Integer.parseInt(ans));
            if (words == null) return false;
            String before = COMMON_NUMBER_WORDS.contains(words)
                    ? "\\b(?:get|gets|is|are|equals?|makes?|leaves|answer)\\s+" : "(?<![A-Za-z])";
            return Pattern.compile(before + words.replace(" ", "[\\s-]+") + "(?![A-Za-z]|-[A-Za-z])", Pattern.CASE_INSENSITIVE)
                    .matcher(body).find();
        }
        if (ans.length() >= 2 && ans.matches("[A-Za-z]+")) {
            String joined = body.replaceAll("(?<=[A-Za-z])[-.·–](?=[A-Za-z])", "");
            return Pattern.compile("(?<![A-Za-z])" + ans + "(?![A-Za-z])", Pattern.CASE_INSENSITIVE).matcher(joined).find()
                    || Pattern.compile("(?<![A-Za-z'])" + String.join("[\\s,]+", ans.split("")) + "(?![A-Za-z'])",
                            Pattern.CASE_INSENSITIVE).matcher(body).find();
        }
        return false;
    }

    /**
     * True if {@code text} gives away {@code correctAnswer}. Single characters are checked too; letters only
     * where they read as the answer, and "a"/"i" never as bare words. Mirrors {@code guardrails.answer_leaks}.
     */
    public static boolean answerLeaks(String text, String correctAnswer) {
        String body = text != null ? text : "";
        String ans = correctAnswer != null ? correctAnswer.trim() : "";
        if (body.isEmpty() || ans.isEmpty()) return false;
        String esc = Pattern.quote(ans);
        String q = "[" + QUOTES + "]?";
        Pattern explicit = Pattern.compile(
                "(?:the\\s+(?:correct\\s+)?answer\\s+is|answer's|equals|is\\s+equal\\s+to|=)\\s*" + q + esc + q + "(?![A-Za-z0-9])",
                Pattern.CASE_INSENSITIVE);
        if (explicit.matcher(body).find()) return true;

        if (leaksInWords(body, ans)) return true;
        if (ans.length() >= 2) {
            return Pattern.compile("(?<![A-Za-z0-9])" + esc + "(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE).matcher(body).find();
        }
        char c = ans.charAt(0);
        if (Character.isDigit(c)) {
            return Pattern.compile("(?<![A-Za-z0-9.])" + esc + "(?![A-Za-z0-9])").matcher(body).find();
        }
        if (Character.isLetter(c)) {
            if (Pattern.compile("[" + QUOTES + "]" + esc + "[" + QUOTES + "]", Pattern.CASE_INSENSITIVE).matcher(body).find()) {
                return true;
            }
            Pattern keyword = Pattern.compile(
                    "\\b(?:letter|sound|starts?\\s+with|begins?\\s+with|ends?\\s+with|it's|is)\\s+" + q + esc + "(?![A-Za-z0-9'])",
                    Pattern.CASE_INSENSITIVE);
            if (keyword.matcher(body).find()) return true;
            String lower = ans.toLowerCase(Locale.ROOT);
            if (!lower.equals("a") && !lower.equals("i")) {
                return Pattern.compile("(?<![A-Za-z0-9'])" + esc + "(?![A-Za-z0-9'])", Pattern.CASE_INSENSITIVE).matcher(body).find();
            }
            return false;
        }
        return body.contains(ans);
    }

    /** An explanation written by the model for a parent: no links, and at most 200 characters. */
    public static String parentSafeText(String text) {
        if (text == null) return "";
        String clean = MARKDOWN_LINK_PATTERN.matcher(text).replaceAll("$1");
        clean = URL_PATTERN.matcher(clean).replaceAll("");
        clean = BARE_DOMAIN_PATTERN.matcher(clean).replaceAll("").replaceAll("[<>]", "").replaceAll("\\s+", " ").trim();
        return clean.length() <= 200 ? clean : clean.substring(0, 199).trim() + "…";
    }

    public String enforceChildSafeOutput(String reply, boolean hintMode, String correctAnswer, String ageBand) {
        return enforceChildSafeOutput(reply, hintMode, correctAnswer, ageBand, false);
    }

    /**
     * Strips links, softens harsh words, blocks spoilers in hint mode, trims to the band's sentence cap and,
     * with {@code enforceReadingLevel} (model-generated text), replaces text above the band's reading level.
     */
    public String enforceChildSafeOutput(String reply, boolean hintMode, String correctAnswer, String ageBand,
                                         boolean enforceReadingLevel) {
        String band = normalizeAgeBand(ageBand);
        int maxSentences = (int) BAND_LIMITS.get(band)[0];

        String text = reply != null ? reply.trim() : "";
        if (text.isEmpty()) {
            text = GENERIC_FALLBACK;
        }

        if (URL_PATTERN.matcher(text).find() || BARE_DOMAIN_PATTERN.matcher(text).find()
                || MARKDOWN_LINK_PATTERN.matcher(text).find()) {
            text = MARKDOWN_LINK_PATTERN.matcher(text).replaceAll("$1");
            text = URL_PATTERN.matcher(text).replaceAll("");
            text = BARE_DOMAIN_PATTERN.matcher(text).replaceAll("");
            text = text.replaceAll("\\s{2,}", " ").trim();
            if (!text.matches("(?s).*[A-Za-z].*")) {
                text = URL_FALLBACK;
            }
        }

        for (String[] pair : HARSH_PHRASES) {
            text = Pattern.compile("\\b" + Pattern.quote(pair[0]) + "\\b", Pattern.CASE_INSENSITIVE)
                    .matcher(text).replaceAll(Matcher.quoteReplacement(pair[1]));
        }

        if (hintMode && answerLeaks(text, correctAnswer)) {
            text = SPOILER_FALLBACK;
        }

        List<String> sentences = splitSentences(text);
        if (sentences.size() > maxSentences) {
            text = String.join(" ", sentences.subList(0, maxSentences));
        }

        if (enforceReadingLevel && !readingLevelOk(text, band)) {
            text = GENERIC_FALLBACK;
        }
        return text;
    }

    // =========================================================================================

    private static void record(List<String> redactionsOut, String tag) {
        if (redactionsOut != null && !redactionsOut.contains(tag)) {
            redactionsOut.add(tag);
        }
    }

    private String replaceAndRecord(Pattern pattern, String input, String replacement, String tag, List<String> redactionsOut) {
        Matcher m = pattern.matcher(input);
        if (m.find()) {
            record(redactionsOut, tag);
            return m.replaceAll(Matcher.quoteReplacement(replacement));
        }
        return input;
    }

    public record GuardrailCheckResult(boolean blocked, String status, String reasonCode, String safeMessage,
                                       String sanitizedText, List<String> redactions,
                                       String escalation, boolean pauseSession) {

        public static GuardrailCheckResult blocked(String reasonCode, String safeMessage) {
            return new GuardrailCheckResult(true, "GUARDRAIL_BLOCKED", reasonCode, safeMessage, "", List.of(), null, false);
        }

        /** Child distress: never echo the text back, alert the parent, pause the session. */
        public static GuardrailCheckResult distress() {
            return new GuardrailCheckResult(true, "GUARDRAIL_BLOCKED", REASON_CHILD_DISTRESS, DISTRESS_SAFE_MESSAGE,
                    "", List.of(), ESCALATION_PARENT_ALERT, true);
        }

        public static GuardrailCheckResult ok(String sanitizedText, List<String> redactions) {
            return new GuardrailCheckResult(false, "OK", null, "", sanitizedText, redactions, null, false);
        }

        public boolean childDistress() {
            return REASON_CHILD_DISTRESS.equals(reasonCode);
        }

        /** The child typed something that identifies them or where they live. */
        public boolean personalInfoDisclosed() {
            return redactions != null && redactions.stream().anyMatch(PERSONAL_INFO_REDACTIONS::contains);
        }
    }
}
