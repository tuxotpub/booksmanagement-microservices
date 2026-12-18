/** Default VARCHAR(255) column size of the backend tables. */
export const MAX_LENGTH = 255;

/** At least one non-whitespace character (a required field must not be "  "). */
export const NOT_BLANK = /\S/;

/** An email address, as permissive as Angular's `email` validator: something@domain, no spaces. */
export const EMAIL = /^[^\s@]+@[^\s@.]+(\.[^\s@.]+)*$/;

/** Example of an ISNI (International Standard Name Identifier): an author's public key, a plain string like an ISBN. */
export const ISNI_EXAMPLE = '000000012146438X';

/** One message per invalid field of a form model. */
export type FieldErrors<M> = Partial<Record<keyof M, string>>;

/** A required text: not blank and at most [MAX_LENGTH] characters. */
export function requiredText(label: string, value: string): string | undefined {
  if (!NOT_BLANK.test(value)) {
    return `${label} is required`;
  }
  return maxText(label, value);
}

/** An optional text: at most [MAX_LENGTH] characters. */
export function maxText(label: string, value: string): string | undefined {
  return value.length > MAX_LENGTH ? `${label} must be at most ${MAX_LENGTH} characters` : undefined;
}

/** Only the fields that have a message. */
export function compactErrors<M>(errors: FieldErrors<M>): FieldErrors<M> {
  return Object.fromEntries(Object.entries(errors).filter(([, message]) => !!message)) as FieldErrors<M>;
}
