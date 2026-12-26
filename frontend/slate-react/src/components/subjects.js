/** Course titles are written for the database; families see the plain subject name. */
export function subjectName(title = '') {
  if (/arithmetic/i.test(title)) return 'Maths';
  if (/reading/i.test(title)) return 'Reading';
  if (/writing/i.test(title)) return 'Writing';
  return title;
}
