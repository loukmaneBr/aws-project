/** Short unique id with a prefix. Prefixes matter: u- users, t- teachers, s- students, p- parents. */
export const uid = (prefix = 'id') => `${prefix}-${Math.random().toString(36).slice(2, 9)}${Date.now().toString(36).slice(-3)}`;
