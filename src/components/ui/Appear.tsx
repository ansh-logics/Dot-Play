import { useRef, type HTMLAttributes } from "react";
import { useAppear, type AppearMotion } from "../../lib/motion";

/** A box that plays `motion` when it is added, and backwards when the AnimatePresence around it takes it away. */
export function Appear({ motion, ...rest }: HTMLAttributes<HTMLDivElement> & { motion: AppearMotion }) {
  const ref = useRef<HTMLDivElement>(null);
  const leaving = useAppear(ref, motion);
  return <div ref={ref} data-leaving={leaving || undefined} {...rest} />;
}
