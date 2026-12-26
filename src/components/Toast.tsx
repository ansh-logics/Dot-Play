import { useEffect, useRef } from "react"
import { AnimatePresence } from "motion/react"
import { APPEAR, useAppear } from "../lib/motion"
import { TOAST_MS, TOAST_WITH_ACTION_MS, type ToastAction } from "../lib/toast"
import { LiquidGlassSurface } from "./ui/LiquidGlassSurface"

interface ToastProps {
  message: string | null
  /** One button, such as Undo. The toast stays longer so it can be reached. */
  action?: ToastAction | null
  onDismiss: () => void
}

/** One short message at a time: the next one takes its place in the same card. */
export function Toast({ message, action, onDismiss }: ToastProps) {
  useEffect(() => {
    if (!message) return

    const timer = setTimeout(() => {
      onDismiss()
    }, action ? TOAST_WITH_ACTION_MS : TOAST_MS)

    return () => clearTimeout(timer)
  }, [message, action, onDismiss])

  return (
    <AnimatePresence>
      {message && <ToastCard message={message} action={action} onDismiss={onDismiss} />}
    </AnimatePresence>
  )
}

function ToastCard({ message, action, onDismiss }: ToastProps) {
  const cardRef = useRef<HTMLDivElement>(null)
  const leaving = useAppear(cardRef, APPEAR.toast)

  return (
    <div
      className="nothing-toast-container"
      role="status"
      aria-live="polite"
      data-leaving={leaving || undefined}
      onClick={onDismiss}
    >
      <LiquidGlassSurface
        ref={cardRef}
        as="div"
        variant="toast"
        radius={12}
        className="nothing-toast-card"
      >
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
