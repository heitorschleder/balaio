import styles from "./SandboxTag.module.css";

/** Marks the environment: sample products, no real goods or money. */
export function SandboxTag() {
  return (
    <span className={styles.tag} title="Sandbox: sample products, no real goods or money">
      Sandbox
    </span>
  );
}
