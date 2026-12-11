import { useEffect } from "react"
import { TOAST_MS, TOAST_WITH_ACTION_MS, type ToastAction } from "../lib/toast"
import { LiquidGlassSurface } from "./ui/LiquidGlassSurface"

interface ToastProps {
  message: string | null
  /** One button, such as Undo. The toast stays longer so it can be reached. */
  action?: ToastAction | null
  onDismiss: () => void
}

export function Toast({ message, action, onDismiss }: ToastProps) {
  useEffect(() => {
    if (!message) return

    const timer = setTimeout(() => {
      onDismiss()
    }, action ? TOAST_WITH_ACTION_MS : TOAST_MS)

    return () => clearTimeout(timer)
  }, [message, action, onDismiss])

  if (!message) return null

  return (
    <div
      className="nothing-toast-container"
      role="status"
      aria-live="polite"
      onClick={onDismiss}
    >
      <LiquidGlassSurface
        as="div"
        variant="toast"
        radius={12}
        className="nothing-toast-card"
      >
        <span className="dot-red-accent small" aria-hidden="true" />
        <span className="nothing-toast-text">{message}</span>
        {action && (
          <button
            type="button"
            className="nothing-toast-action"
            onClick={(e) => {
              e.stopPropagation()
              action.run()
              onDismiss()
            }}
          >
            {action.label}
          </button>
        )}
      </LiquidGlassSurface>
    </div>
  )
}
