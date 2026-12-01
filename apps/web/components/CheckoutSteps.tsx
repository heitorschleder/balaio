import { Icon, type IconComponent } from "@heitorschleder/trama";
import { Check, CreditCard, MapPin, ShoppingCart, Truck } from "lucide-react";
import { CHECKOUT_STEPS, type CheckoutStepKey, stepStates } from "@/lib/checkout-steps";
import styles from "./CheckoutSteps.module.css";

const ICONS: Record<CheckoutStepKey, IconComponent> = { cart: ShoppingCart, address: MapPin, payment: CreditCard, delivery: Truck };
const STATE_TEXT = { done: "done", current: "current step", upcoming: "next" } as const;

/** Cart → Address → Payment → Delivery, with the shopper's place marked by weight, icon and text. */
export function CheckoutSteps({ current }: { current: CheckoutStepKey }) {
  const states = stepStates(current);
  return (
    <ol className={styles.steps} aria-label="Checkout steps">
      {CHECKOUT_STEPS.map((step, index) => {
        const state = states[index]!;
        return (
          <li key={step.key} className={`${styles.step} ${styles[state]}`} aria-current={state === "current" ? "step" : undefined}>
            <span className={styles.marker}>
              <Icon icon={state === "done" ? Check : ICONS[step.key]} size="sm" />
            </span>
            <span className={styles.label} aria-hidden="true">
              {step.label}
            </span>
            <span className="tr-visually-hidden">{`${step.label}, ${STATE_TEXT[state]}`}</span>
          </li>
        );
      })}
    </ol>
  );
}
