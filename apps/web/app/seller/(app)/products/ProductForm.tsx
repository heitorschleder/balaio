"use client";

import { useActionState } from "react";
import { Notice, SubmitButton } from "@heitorschleder/trama";
import type { ProductField } from "@/lib/product-form";
import { STATUSES } from "@/lib/product-form";
import type { Category } from "@/lib/types";
import { createProduct, updateProduct, type ProductFormState } from "./actions";
import styles from "./products.module.css";
import { STATUS_LABELS } from "./status";

const IDLE: ProductFormState = { status: "idle", message: "", errors: {}, values: {} };

type Props = {
  categories: Category[];
  initial: Record<ProductField, string>;
} & ({ mode: "create" } | { mode: "update"; productId: string; version: number });

export function ProductForm(props: Props) {
  const action = props.mode === "create" ? createProduct : updateProduct.bind(null, props.productId);
  const [state, formAction] = useActionState(action, IDLE);
  const value = (name: ProductField) => state.values[name] ?? props.initial[name];
  const version = props.mode === "update" ? (state.version ?? props.version) : undefined;

  const fieldProps = (name: ProductField) => ({
    id: name,
    name,
    defaultValue: value(name),
    "aria-invalid": state.errors[name] ? true : undefined,
    "aria-describedby": state.errors[name] ? `${name}-error` : undefined,
  });
  const error = (name: ProductField) =>
    state.errors[name] && (
      <span id={`${name}-error`} className="tr-field__error">
        {state.errors[name]}
      </span>
    );

  return (
    <form action={formAction} className={styles.form} noValidate>
      {version !== undefined && <input type="hidden" name="version" value={version} />}
      <div key={state.revision ?? 0} className={styles.fields}>

        {props.mode === "create" ? (
          <div className="tr-field">
            <label htmlFor="sku" className="tr-field__label">
              SKU
            </label>
            <input {...fieldProps("sku")} className="tr-input tr-mono" maxLength={64} spellCheck={false} />
            <span className="tr-field__hint">Your own code for this product. It cannot change later.</span>
            {error("sku")}
          </div>
        ) : (
          <div className="tr-field">
            <span className="tr-field__label">SKU</span>
            <span className="tr-mono">{props.initial.sku}</span>
          </div>
        )}

        <div className="tr-field">
          <label htmlFor="title" className="tr-field__label">
            Title
          </label>
          <input {...fieldProps("title")} className="tr-input" maxLength={120} />
          {error("title")}
        </div>

        <div className="tr-field">
          <label htmlFor="description" className="tr-field__label">
            Description <span className="tr-muted">(optional)</span>
          </label>
          <textarea {...fieldProps("description")} rows={6} maxLength={5000} className={`tr-input ${styles.textarea}`} />
          {error("description")}
        </div>

        <div className={styles.row}>
          <div className="tr-field">
            <label htmlFor="categorySlug" className="tr-field__label">
              Category
            </label>
            <select {...fieldProps("categorySlug")} className="tr-input">
              <option value="">Choose…</option>
              {props.categories.map((category) => (
                <option key={category.slug} value={category.slug}>
                  {category.name}
                </option>
              ))}
            </select>
            {error("categorySlug")}
          </div>
          <div className="tr-field">
            <label htmlFor="price" className="tr-field__label">
              Price (R$)
            </label>
            <input {...fieldProps("price")} inputMode="decimal" className="tr-input tr-num" />
            {error("price")}
          </div>
          <div className="tr-field">
            <label htmlFor="status" className="tr-field__label">
              Status
            </label>
            <select {...fieldProps("status")} className="tr-input">
              {STATUSES.map((status) => (
                <option key={status} value={status}>
                  {STATUS_LABELS[status].label}
                </option>
              ))}
            </select>
            {error("status")}
          </div>
        </div>
        <p className="tr-field__hint">
          Draft: {STATUS_LABELS.DRAFT.help} Active: {STATUS_LABELS.ACTIVE.help} Archived: {STATUS_LABELS.ARCHIVED.help}
        </p>

      </div>

      {state.status === "error" && <Notice tone="error">{state.message}</Notice>}
      {state.status === "conflict" && props.mode === "update" && (
        <Notice tone="error">
          {state.message} <a href={`/seller/products/${props.productId}`}>Reload the product</a>
        </Notice>
      )}
      {state.status === "saved" && <Notice tone="success">{state.message}</Notice>}

      <div>
        <SubmitButton pendingLabel="Saving…">{props.mode === "create" ? "Create product" : "Save changes"}</SubmitButton>
      </div>
    </form>
  );
}
