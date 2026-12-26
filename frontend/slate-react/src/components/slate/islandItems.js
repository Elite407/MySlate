/**
 * What each skill builds on Pip's island. x and y are the middle of the item, in percent of the scene.
 * `skill` finishes "You built this by learning …".
 */
export const ISLAND_ITEMS = {
  // The bay: maths
  'counting-to-10': { art: 'stones', name: 'the stepping stones', skill: 'to count to 10', x: 30, y: 57 },
  'number-comparison': { art: 'boats', name: 'the big boat and the little boat', skill: 'which number is bigger', x: 7, y: 47 },
  'single-digit-addition': { art: 'jetty', name: 'the jetty', skill: 'to add', x: 20, y: 44 },
  'single-digit-subtraction': { art: 'rod', name: 'the fishing rod', skill: 'to take away', x: 32, y: 40 },
  'place-value-tens-ones': { art: 'lighthouse', name: 'the lighthouse', skill: 'tens and ones', x: 20, y: 22 },
  'two-digit-addition-regrouping': { art: 'sailboat', name: 'the sailing boat', skill: 'to carry a ten', x: 7, y: 71 },
  'two-digit-subtraction-regrouping': { art: 'bridge', name: 'the bridge', skill: 'to borrow a ten', x: 20, y: 66 },
  'subtraction-across-zero': { art: 'lantern', name: 'the bridge lantern', skill: 'to borrow past a zero', x: 31, y: 75 },
  'multiplication-equal-groups': { art: 'ducks', name: 'the rows of ducks', skill: 'to make equal groups', x: 17, y: 89 },
  'division-equal-sharing': { art: 'picnic', name: 'the picnic', skill: 'to share equally', x: 42, y: 84 },
  'arithmetic-word-problems': { art: 'chest', name: 'the treasure chest', skill: 'to solve number stories', x: 31, y: 89 },
  // The story garden: reading
  'letter-sounds': { art: 'flowers', name: 'the singing flowers', skill: 'letter sounds', x: 46, y: 64 },
  'cvc-short-vowels': { art: 'mushroom', name: 'the mushroom house', skill: 'to read short words', x: 57, y: 55 },
  'silent-e-words': { art: 'owlTree', name: 'the quiet owl tree', skill: 'the silent e', x: 45, y: 28 },
  'digraphs-sh-th-ch': { art: 'birds', name: 'the chatty birds', skill: 'sh, th and ch', x: 57, y: 19 },
  'vowel-teams': { art: 'butterflies', name: 'the butterfly pair', skill: 'vowel teams', x: 46, y: 46 },
  'reading-fluency': { art: 'bookNook', name: 'the book nook', skill: 'to read smoothly', x: 58, y: 76 },
  // The workshop: writing
  'letter-tracing-bd': { art: 'paints', name: 'the paint pots', skill: 'to write b and d', x: 72, y: 72 },
  'letter-tracing-pq': { art: 'kites', name: 'the two kites', skill: 'to write p and q', x: 87, y: 22 },
  'cvc-spelling': { art: 'bench', name: 'the workbench', skill: 'to spell short words', x: 72, y: 50 },
  'phonetic-spelling': { art: 'postbox', name: 'the postbox', skill: 'to spell by sound', x: 84, y: 62 },
  'silent-e-spelling': { art: 'windmill', name: 'the windmill', skill: 'to spell silent e words', x: 72, y: 26 },
};

/** The skills on the island that this app knows how to draw. */
export function drawableItems(items) {
  return (Array.isArray(items) ? items : []).filter((i) => ISLAND_ITEMS[i.skill]).map((i) => ({ ...ISLAND_ITEMS[i.skill], ...i, about: ISLAND_ITEMS[i.skill].skill }));
}

/** What Pip says about one item. */
export function itemSpeech({ name, about, stage }) {
  const title = name.charAt(0).toUpperCase() + name.slice(1);
  if (stage === 'BUILT') return `${title}! You built this by learning ${about}.`;
  if (stage === 'STARTED') return `We’ve started ${name}. A bit more practice will finish the job!`;
  return 'Something new can go here. Let’s find out what!';
}

const seenKey = (childId) => `myslate_island_seen_${childId}`;

/** Things built since the child last looked at the island. */
export function newlyBuilt(items, childId, storage = globalThis.localStorage) {
  const built = drawableItems(items).filter((i) => i.stage === 'BUILT').map((i) => i.skill);
  try {
    const seen = JSON.parse(storage.getItem(seenKey(childId)) || '[]');
    return built.filter((skill) => !seen.includes(skill));
  } catch {
    return [];
  }
}

export function markIslandSeen(items, childId, storage = globalThis.localStorage) {
  try {
    storage.setItem(seenKey(childId), JSON.stringify(drawableItems(items).filter((i) => i.stage === 'BUILT').map((i) => i.skill)));
  } catch {
    // Only the "something new" sparkle depends on this.
  }
}
