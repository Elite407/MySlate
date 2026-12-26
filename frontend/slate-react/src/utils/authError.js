export function authErrorMessage(error, fallback = 'Unable to complete your request. Please try again.') {
  const status = error?.response?.status;
  const message = error?.response?.data?.message || error?.response?.data?.error;
  // 503 with our own message means something specific is switched off, such as email.
  if (status === 503 && error.response.data?.message) return message;
  if (!error?.response || status >= 500) {
    return 'We cannot connect to the sign-in service right now. Please try again shortly.';
  }
  if (status === 429 && !message) return 'Too many attempts. Please wait a moment before trying again.';
  return typeof message === 'string' && message.trim() ? message : fallback;
}
