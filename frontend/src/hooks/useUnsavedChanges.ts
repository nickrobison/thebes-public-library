"use client";

import { useEffect, useState } from 'react';
import { useBlocker } from '@tanstack/react-router';

interface UnsavedChangesOptions {
  /**
   * Accepted for API compatibility. Navigation is always held behind the
   * unsaved-changes overlay until the user confirms discarding, so the
   * callback is not consulted.
   */
  onRouteChange?: (to: string) => boolean;
}

/**
 * Tracks unsaved changes and guards navigation.
 *
 * Tab/window close is guarded with the native `beforeunload` event. In-app
 * navigation is held by TanStack Router's `useBlocker` until the user confirms
 * discarding the changes, so the browser never silently leaves a dirty form.
 *
 * The hook must be used inside a router (`<RouterProvider>`), matching where the
 * metadata panel is mounted.
 */
export function useUnsavedChanges(
  hasUnsavedChanges: boolean,
  options: UnsavedChangesOptions = {},
) {
  const [showWarning, setShowWarning] = useState(false);

  const blocker = useBlocker({
    shouldBlockFn: () => hasUnsavedChanges,
    enableBeforeUnload: false,
    withResolver: true,
  });

  useEffect(() => {
    const handleBeforeUnload = (event: BeforeUnloadEvent) => {
      if (hasUnsavedChanges) {
        event.preventDefault();
        event.returnValue = '';
        return '';
      }
    };

    window.addEventListener('beforeunload', handleBeforeUnload);
    return () => {
      window.removeEventListener('beforeunload', handleBeforeUnload);
    };
  }, [hasUnsavedChanges]);

  useEffect(() => {
    if (blocker.status === 'blocked') {
      setShowWarning(true);
    }
  }, [blocker.status]);

  const confirmDiscard = () => {
    setShowWarning(false);
    blocker.proceed?.();
    return true;
  };

  const cancelDiscard = () => {
    setShowWarning(false);
    blocker.reset?.();
  };

  // `setShowWarning` is exposed for callers that own the overlay (e.g. the
  // editor modal's close guard). Closing it re-runs the blocker so a pending
  // navigation is not lost.
  const setShowWarningExternal = (open: boolean) => {
    if (open) {
      setShowWarning(true);
      return;
    }
    if (blocker.status === 'blocked') {
      cancelDiscard();
    } else {
      setShowWarning(false);
    }
  };

  return {
    showWarning,
    setShowWarning: setShowWarningExternal,
    confirmDiscard,
    cancelDiscard,
  };
}