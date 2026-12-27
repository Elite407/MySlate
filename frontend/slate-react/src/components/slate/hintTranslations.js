/**
 * Hints in the languages families speak at home, one per mistake the tutor can name. They are shown under
 * the English hint, never instead of it, and keep the English letters because those are what is being learned.
 * tests/unit/hintTranslations.test.js fails if a mistake in the rule table has no translation.
 */
export const HINT_LANGUAGES = {
  hi: { name: 'हिन्दी', voice: 'hi-IN', hear: 'हिन्दी में सुनो' },
  gu: { name: 'ગુજરાતી', voice: 'gu-IN', hear: 'ગુજરાતીમાં સાંભળો' },
};

const HINTS = {
  SUBTRACTION_SMALLER_FROM_LARGER: { hi: 'पहले इकाई देखो। अगर इकाई कम है, तो एक दहाई को दस इकाइयों में बदल लो।', gu: 'પહેલાં એકમ જુઓ. જો એકમ ઓછા હોય, તો એક દશકને દસ એકમમાં બદલી લો.' },
  SUBTRACTION_FORGOT_BORROW: { hi: 'इकाई के लिए बहुत अच्छा बदला! अब दहाई में से एक कम करो।', gu: 'એકમ માટે સરસ બદલ્યું! હવે દશકમાંથી એક ઓછો કરો.' },
  SUBTRACTION_BORROW_ACROSS_ZERO: { hi: 'शून्य ने अपने पड़ोसी को दस दे दिए। इसलिए उसके पास 9 बचे, 10 नहीं।', gu: 'શૂન્યએ પોતાના પડોશીને દસ આપ્યા. એટલે તેની પાસે 9 રહ્યા, 10 નહીં.' },
  ADDITION_FORGOT_CARRY: { hi: 'पहले इकाई जोड़ो। दस बन जाएँ, तो एक दहाई आगे ले जाओ।', gu: 'પહેલાં એકમ ઉમેરો. દસ થાય, તો એક દશક આગળ લઈ જાઓ.' },
  ADDITION_CARRY_CONCATENATED: { hi: 'हर जगह सिर्फ़ एक अंक आता है। बची हुई दहाई आगे ले जाओ।', gu: 'દરેક જગ્યાએ ફક્ત એક જ અંક આવે. વધેલો દશક આગળ લઈ જાઓ.' },
  AMBIGUOUS_REGROUPING: { hi: 'चलो, इकाई को साथ में देखते हैं। अब यह वाला करके देखो।', gu: 'ચાલો, એકમને સાથે જોઈએ. હવે આ કરી જુઓ.' },
  OPERATION_CONFUSION: { hi: 'बीच का निशान देखो। वही बताता है कि क्या करना है।', gu: 'વચ્ચેની નિશાની જુઓ. એ જ કહે છે કે શું કરવાનું છે.' },
  PLACE_VALUE_DIGIT_SWAP: { hi: 'दहाई कौन सी है? इकाई कौन सी है? दोनों को अपनी जगह पर रखो।', gu: 'દશક કયો છે? એકમ કયો છે? બંનેને પોતાની જગ્યાએ મૂકો.' },
  PLACE_VALUE_SHIFT: { hi: 'दहाई और इकाई ध्यान से गिनो।', gu: 'દશક અને એકમ ધ્યાનથી ગણો.' },
  COUNTING_OFF_BY_ONE: { hi: 'बहुत पास हो! संख्या रेखा पर हर छलाँग धीरे-धीरे गिनो।', gu: 'બહુ નજીક છો! સંખ્યા રેખા પર દરેક કૂદકો ધીમે ધીમે ગણો.' },
  MULTIPLICATION_ADDED_INSTEAD: { hi: 'गुणा का मतलब है बराबर समूह। उतने बराबर समूह बनाओ और सब गिनो।', gu: 'ગુણાકાર એટલે સરખા જૂથ. એટલા સરખા જૂથ બનાવો અને બધું ગણો.' },
  MULTIPLICATION_SKIP_COUNT_SLIP: { hi: 'फिर से गिनो, और हर समूह को एक ही बार छुओ।', gu: 'ફરીથી ગણો, અને દરેક જૂથને એક જ વાર અડો.' },
  DIVISION_MULTIPLIED_INSTEAD: { hi: 'बाँटने का मतलब है बराबर हिस्से करना। हर हिस्से में कितने आएँगे?', gu: 'વહેંચવું એટલે સરખા ભાગ કરવા. દરેક ભાગમાં કેટલા આવશે?' },
  DIVISION_GROUP_COUNT_SLIP: { hi: 'एक-एक करके बाँटो, फिर हर हिस्सा दोबारा गिनो।', gu: 'એક એક કરીને વહેંચો, પછી દરેક ભાગ ફરી ગણો.' },
  WORD_PROBLEM_WRONG_OPERATION: { hi: 'कहानी फिर से पढ़ो। चीज़ें मिल रही हैं, जा रही हैं, या बँट रही हैं?', gu: 'વાર્તા ફરી વાંચો. વસ્તુઓ ભેગી થાય છે, જાય છે, કે વહેંચાય છે?' },
  ARITHMETIC_COMPUTATION_SLIP: { hi: 'संख्या को दहाई और इकाई में तोड़ो, और एक-एक कदम गिनो।', gu: 'સંખ્યાને દશક અને એકમમાં છૂટી પાડો, અને એક એક પગલું ગણો.' },
  LETTER_REVERSAL_BD: { hi: 'b का पेट दाईं ओर होता है, और d का बाईं ओर।', gu: 'b નું પેટ જમણી બાજુ હોય છે, અને d નું ડાબી બાજુ.' },
  LETTER_REVERSAL_PQ: { hi: 'देखो, p और q की डंडी किस तरफ़ है? अक्षर पर धीरे-धीरे उँगली चलाओ।', gu: 'જુઓ, p અને q ની દાંડી કઈ બાજુ છે? અક્ષર પર ધીમે ધીમે આંગળી ફેરવો.' },
  REAL_WORD_SUBSTITUTION: { hi: 'वाक्य फिर से पढ़ो। क्या तुम्हारा शब्द वहाँ ठीक लगता है?', gu: 'વાક્ય ફરી વાંચો. શું તમારો શબ્દ ત્યાં બરાબર લાગે છે?' },
  SILENT_E_OMISSION: { hi: 'आखिर में एक चुप अक्षर है जो स्वर की मदद करता है। वह कौन सा है?', gu: 'છેલ્લે એક ચૂપ અક્ષર છે જે સ્વરને મદદ કરે છે. એ કયો છે?' },
  DIGRAPH_CONFUSION: { hi: 'यहाँ दो अक्षर मिलकर एक आवाज़ बनाते हैं। उसे धीरे-धीरे बोलो।', gu: 'અહીં બે અક્ષર મળીને એક અવાજ બનાવે છે. એને ધીમે ધીમે બોલો.' },
  VOWEL_TEAM_CONFUSION: { hi: 'यहाँ दो स्वर साथ मिलकर एक आवाज़ बनाते हैं।', gu: 'અહીં બે સ્વર સાથે મળીને એક અવાજ બનાવે છે.' },
  PHONETIC_SPELLING: { hi: 'आवाज़ तुमने बिल्कुल सही सुनी! यह शब्द उसे खास तरीके से लिखता है।', gu: 'અવાજ તમે બરાબર સાંભળ્યો! આ શબ્દ એને ખાસ રીતે લખે છે.' },
  SHORT_VOWEL_SWAP: { hi: 'हर आवाज़ के लिए एक उँगली दबाओ। बीच वाली आवाज़ ध्यान से सुनो।', gu: 'દરેક અવાજ માટે એક આંગળી દબાવો. વચ્ચેનો અવાજ ધ્યાનથી સાંભળો.' },
  LETTER_ORDER_TRANSPOSITION: { hi: 'अक्षर सब सही हैं! शब्द धीरे बोलो और आवाज़ें क्रम से लिखो।', gu: 'અક્ષર બધા સાચા છે! શબ્દ ધીમે બોલો અને અવાજો ક્રમમાં લખો.' },
  STROKE_DIRECTION_REVERSAL: { hi: 'यह अक्षर दूसरी तरफ़ देखता है। हरे बिंदु से शुरू करो।', gu: 'આ અક્ષર બીજી બાજુ જુએ છે. લીલા ટપકાથી શરૂ કરો.' },
  CONCEPT_PRACTICE_NEEDED: { hi: 'अच्छी कोशिश! इसे छोटे-छोटे कदमों में करो, और हर कदम देखो।', gu: 'સરસ પ્રયત્ન! એને નાના નાના પગલામાં કરો, અને દરેક પગલું તપાસો.' },
};

/** The hint for this mistake in the home language, or '' for English families and codes without one. */
export function homeHint(tag, language) {
  if (!tag || !HINT_LANGUAGES[language]) return '';
  // Letter-team tags carry the letters involved, for example DIGRAPH_CONFUSION_SH.
  const key = HINTS[tag] ? tag : Object.keys(HINTS).find((rule) => tag.startsWith(`${rule}_`));
  return key ? HINTS[key][language] : '';
}
