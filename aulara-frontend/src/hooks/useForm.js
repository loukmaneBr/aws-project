import { useCallback, useRef, useState } from 'react';

/**
 * Minimal controlled-form helper.
 *   const form = useForm(initial, validate);      // validate(values) → { field: 'message' }
 *   <Input {...form.bind('email')} />             // value, onChange, error
 *   <form onSubmit={form.handleSubmit(save)}>
 *   form.setServerErrors(error, { newPassword: 'next' })   // the API's 400 `fieldErrors` onto the matching inputs
 */
export function useForm(initialValues, validate) {
  const [values, setValues] = useState(initialValues);
  const [errors, setErrors] = useState({});
  const fields = useRef(Object.keys(initialValues));

  const setValue = useCallback((name, value) => {
    setValues((current) => ({ ...current, [name]: value }));
    setErrors((current) => (current[name] ? { ...current, [name]: undefined } : current));
  }, []);

  const bind = (name) => ({
    name,
    value: values[name] ?? '',
    onChange: (event) => setValue(name, event.target.value),
    error: errors[name],
  });

  /**
   * Puts the per-field messages of a 400 (`error.fieldErrors`: `[{ field, message }]`, backend field names) on the inputs they belong to.
   * `names` renames a backend field to the form's field. Answers whether any message found an input, so the caller can fall back
   * to showing `error.message` when none did.
   */
  const setServerErrors = useCallback((error, names = {}) => {
    const placed = {};
    for (const { field, message } of error?.fieldErrors ?? []) {
      const name = names[field] ?? field;
      if (fields.current.includes(name) && !placed[name]) placed[name] = message;
    }
    if (Object.keys(placed).length === 0) return false;
    setErrors((current) => ({ ...current, ...placed }));
    return true;
  }, []);

  const handleSubmit = (onValid) => (event) => {
    event?.preventDefault();
    const form = event?.currentTarget;
    const found = validate ? validate(values) : {};
    const clean = Object.fromEntries(Object.entries(found).filter(([, message]) => message));
    setErrors(clean);
    if (Object.keys(clean).length === 0) onValid(values);
    // Move focus to the first invalid control once the errors have rendered.
    else requestAnimationFrame(() => form?.querySelector?.('[aria-invalid="true"]')?.focus());
  };

  const reset = useCallback((next = initialValues) => {
    setValues(next);
    setErrors({});
  }, [initialValues]);

  return { values, errors, setValue, setValues, setServerErrors, bind, handleSubmit, reset };
}
