/**
 * Short stories made only from sounds the child has learned. `needs` lists the reading skills a story uses,
 * and tests/unit/stories.test.js checks every word against them, so a new story can't sneak in a hard word.
 */
const BASE = ['letter-sounds', 'cvc-short-vowels'];
const MAGIC_E = 'silent-e-words';
const TEAMS2 = 'digraphs-sh-th-ch';
const VOWEL_TEAMS = 'vowel-teams';

/** Little words children learn by sight, because sounding them out doesn't work yet. */
export const SIGHT_WORDS = ['a', 'i', 'the', 'to', 'and', 'he', 'she', 'we', 'my', 'no', 'go', 'so', 'was', 'said', 'of', 'they'];

export const STORIES = [
  {
    id: 'red-hat', title: 'The Red Hat', picture: '🎩', needs: BASE,
    pages: [['🐱', 'A cat sat on a mat.'], ['🐀', 'A rat ran to the mat.'], ['🎩', 'The rat had a red hat.'], ['🐱', 'The cat got the hat!'], ['🐀', 'The rat was sad.'], ['🎩', 'The cat and the rat sit in the hat.']],
    question: 'What did the rat have?', choices: ['a hat', 'a bun', 'a cup'], answer: 'a hat',
  },
  {
    id: 'pip-mud', title: 'Pip in the Mud', picture: '🛁', needs: BASE,
    pages: [['☀️', 'Pip is in the sun.'], ['🐸', 'Pip can hop. Hop, hop, hop!'], ['💦', 'Pip got in the mud.'], ['🟤', 'The mud is wet. Pip is wet.'], ['🛁', 'Get in the tub, Pip!'], ['😊', 'Pip has fun in the tub.']],
    question: 'What did Pip hop into?', choices: ['the bed', 'the mud', 'a bus'], answer: 'the mud',
  },
  {
    id: 'big-bus', title: 'The Big Bus', picture: '🚌', needs: BASE,
    pages: [['🚌', 'Dad and I ran to the bus.'], ['🐷', 'A pig sat on the bus.'], ['🐔', 'A hen sat on the pig.'], ['🐶', 'A dog sat on the hen.'], ['🛑', 'The bus can not go!'], ['🚕', 'So Dad and I got a cab.']],
    question: 'Who sat on the pig?', choices: ['a dog', 'Dad', 'a hen'], answer: 'a hen',
  },
  {
    id: 'red-kite', title: 'The Kite', picture: '🪁', needs: [...BASE, MAGIC_E],
    pages: [['🪁', 'Sam made a kite.'], ['🌬️', 'The kite rose up and up.'], ['😮', 'It hit the top of a pole!'], ['😢', 'Sam was sad.'], ['🪢', 'Dad has a rope.'], ['🎉', 'Dad got the kite!']],
    question: 'Who got the kite?', choices: ['Dad', 'a cat', 'Sam'], answer: 'Dad',
  },
  {
    id: 'five-cakes', title: 'Jane Bakes', picture: '🎂', needs: [...BASE, MAGIC_E],
    pages: [['🎂', 'Jane made a cake.'], ['😋', 'Mike ate a bite.'], ['🐶', 'The dog ate a bite.'], ['🐀', 'Five mice ate a lot!'], ['😠', 'No cake! Jane was mad.'], ['🧁', 'So Jane made nine cakes.']],
    question: 'How many mice ate the cake?', choices: ['nine', 'five', 'ten'], answer: 'five',
  },
  {
    id: 'fish-wish', title: 'The Fish and the Chips', picture: '🐟', needs: [...BASE, TEAMS2],
    pages: [['🐟', 'This is a big fish.'], ['👦', 'Josh sat with the fish.'], ['🍟', 'Josh had a dish of chips.'], ['🗨️', 'The fish said, “I wish I had chips.”'], ['🤲', 'So Josh fed the fish a chip.'], ['🐟', 'Then the fish got the lot!']],
    question: 'What was in the dish?', choices: ['chips', 'mud', 'a moth'], answer: 'chips',
  },
  {
    id: 'wet-shed', title: 'The Wet Shed', picture: '🛖', needs: [...BASE, TEAMS2],
    pages: [['🛖', 'Beth and Chad sat in a shed.'], ['🐔', 'A hen ran in. Then a pig ran in.'], ['🦋', 'Then a moth got in.'], ['😄', '“This is such fun!” said Chad.'], ['🌞', 'Then the sun got hot.'], ['🏃', 'So they ran on the path.']],
    question: 'Who was in the shed with Beth?', choices: ['a fish', 'Chad', 'a dog'], answer: 'Chad',
  },
  {
    id: 'shade-shape', title: 'The Shape in the Shade', picture: '🌳', needs: [...BASE, MAGIC_E, TEAMS2],
    pages: [['🌳', 'Beth sat in the shade.'], ['👤', 'A shape was on the path.'], ['👃', 'It had a big nose.'], ['😮', 'Then the shape got up!'], ['🐶', 'It was a dog.'], ['🦴', 'Beth gave the dog a bone.']],
    question: 'What was the shape?', choices: ['a moth', 'a cat', 'a dog'], answer: 'a dog',
  },
  {
    id: 'goat-boat', title: 'The Goat in the Boat', picture: '⛵', needs: [...BASE, VOWEL_TEAMS],
    pages: [['🐐', 'A goat sat in a boat.'], ['🌊', 'The sea was deep.'], ['💧', 'The boat had a leak!'], ['🦭', 'A seal had a pail.'], ['🪣', 'Dip the pail! Dip the pail!'], ['⛵', 'The goat and the seal can sail.']],
    question: 'What did the seal have?', choices: ['a pail', 'a coat', 'a bag'], answer: 'a pail',
  },
  {
    id: 'toad-road', title: 'The Toad on the Road', picture: '🐸', needs: [...BASE, VOWEL_TEAMS],
    pages: [['🌧️', 'I can see the rain.'], ['🧥', 'I need a coat.'], ['🐸', 'A toad sat on the road.'], ['🗨️', '“I need no coat!” said the toad.'], ['🦶', 'I ran and got wet feet.'], ['😄', 'The toad and I hop in the rain.']],
    question: 'Who said, “I need no coat”?', choices: ['the goat', 'the toad', 'Dad'], answer: 'the toad',
  },
];

/** A child who can read "ship" can read "sip": later reading skills show the earlier ones are there. */
const LATER = [MAGIC_E, TEAMS2, VOWEL_TEAMS, 'reading-fluency'];

/** Stories this child can read with what they have already built on Pip's island. */
export function readableStories(island) {
  const built = new Set((Array.isArray(island) ? island : []).filter((i) => i.stage === 'BUILT').map((i) => i.skill));
  if (LATER.some((skill) => built.has(skill))) BASE.forEach((skill) => built.add(skill));
  return STORIES.filter((story) => story.needs.every((skill) => built.has(skill)));
}
