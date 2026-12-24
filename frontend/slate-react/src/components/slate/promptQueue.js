/** Which studio prompt comes next. The server sends prompts best-first for this child. */

export const promptKey = (prompt) => prompt?.questionId ?? prompt?.word ?? prompt?.targetWord ?? null;

/**
 * Index of the best prompt not seen in this visit. Once every prompt has been seen, starts over with
 * the best one, only avoiding an immediate repeat.
 */
export function nextPromptIndex(prompts, seenKeys) {
  const unseen = prompts.findIndex((p) => !seenKeys.includes(promptKey(p)));
  if (unseen >= 0) return unseen;
  const last = seenKeys[seenKeys.length - 1];
  return Math.max(0, prompts.findIndex((p) => promptKey(p) !== last));
}
