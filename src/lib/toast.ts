/** A button on a toast, such as Undo. */
export interface ToastAction {
  label: string;
  run: () => void;
}

/** Shows a short message at the edge of the window, optionally with one button. */
export type ShowToast = (message: string, action?: ToastAction) => void;

/** How long a toast stays: longer when it carries a button the listener may want to reach. */
export const TOAST_MS = 3000;
export const TOAST_WITH_ACTION_MS = 6000;
