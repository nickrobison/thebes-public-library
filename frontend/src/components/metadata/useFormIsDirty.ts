"use client";

import { useSyncExternalStore } from 'react';
import type { CphFormApi } from '@nickrobison/colophon-forms';

/**
 * Subscribes to a Colophon/TanStack form and returns its `isDirty` flag.
 *
 * The colophon form API exposes its reactive store via `store` (without a React
 * `useStore` binding on the public type), so this wraps `useSyncExternalStore`
 * around it to read the dirty flag reactively.
 */
export function useFormIsDirty<TValues>(form: CphFormApi<TValues>): boolean {
  return useSyncExternalStore(
    (onChange) => {
      const subscription = form.store.subscribe(onChange);
      return () => subscription.unsubscribe();
    },
    () => form.store.get().isDirty,
    () => form.store.get().isDirty,
  );
}