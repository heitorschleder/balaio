import { describe, expect, it, vi } from "vitest";
import { widgetScriptUrl } from "./prosa-widget";

describe("widgetScriptUrl", () => {
  it("is null when the variable is unset or blank, without a warning", () => {
    const warn = vi.fn();
    expect(widgetScriptUrl(undefined, warn)).toBeNull();
    expect(widgetScriptUrl("", warn)).toBeNull();
    expect(widgetScriptUrl("  ", warn)).toBeNull();
    expect(warn).not.toHaveBeenCalled();
  });

  it("keeps an absolute http or https address", () => {
    expect(widgetScriptUrl("http://127.0.0.1:8611/widget/widget.js")).toBe("http://127.0.0.1:8611/widget/widget.js");
    expect(widgetScriptUrl(" https://support.example.com/widget/widget.js ")).toBe(
      "https://support.example.com/widget/widget.js",
    );
  });

  it.each(["prosa", "/widget/widget.js", "javascript:alert(1)", "ftp://example.com/widget.js", "http://"])(
    "drops %s with a warning naming the variable",
    (value) => {
      const warn = vi.fn();
      expect(widgetScriptUrl(value, warn)).toBeNull();
      expect(warn).toHaveBeenCalledOnce();
      expect(warn).toHaveBeenCalledWith(expect.stringContaining("PROSA_WIDGET_URL"));
    },
  );
});
