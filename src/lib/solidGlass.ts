/**
 * Linux's web engine (WebKitGTK) often draws no backdrop blur. The app's glass panels count on
 * that blur to stay readable, so without it a panel is a see-through sheet over whatever is
 * behind it.
 *
 * The app already has a solid look for the system's "reduce transparency" setting, written as
 * `@media (prefers-reduced-transparency: reduce)` blocks next to each surface. On Linux this
 * turns that look on by copying those rules out of their media query, so the two never drift
 * apart.
 */

const SOLID_QUERY = "prefers-reduced-transparency";

/** Whether this is desktop Linux (Android's browser also says "Linux"). */
export function isLinux(userAgent: string): boolean {
  return userAgent.includes("Linux") && !userAgent.includes("Android");
}

/** The little of a CSS rule this needs; a real CSSRule fits, and so does a test's stand-in. */
export interface RuleLike {
  cssText: string;
  /** The condition of an @media rule. */
  conditionText?: string;
  /** The rules inside a grouping rule (@media, @supports, @layer). */
  cssRules?: ArrayLike<RuleLike>;
}

/** The text of every rule inside a "reduce transparency" block, however deep the block sits. */
export function solidRules(rules: ArrayLike<RuleLike>): string[] {
  const found: string[] = [];
  for (const rule of Array.from(rules)) {
    if (!rule.cssRules) continue;
    if (rule.conditionText?.includes(SOLID_QUERY)) {
      found.push(...Array.from(rule.cssRules, (inner) => inner.cssText));
    } else {
      found.push(...solidRules(rule.cssRules));
    }
  }
  return found;
}

/** Turns the solid look on for this page, and keeps it on as more styles load. */
export function applySolidGlass(doc: Document = document): void {
  doc.documentElement.classList.add("is-linux");
  const out = doc.createElement("style");
  out.dataset.solidGlass = "";
  doc.head.appendChild(out);
  /** Each stylesheet read so far, and how many rules it had (a sheet still loading has none). */
  const seen = new WeakMap<CSSStyleSheet, number>();

  const copy = () => {
    let added = "";
    for (const sheet of Array.from(doc.styleSheets)) {
      if (sheet.ownerNode === out) continue;
      let rules: CSSRuleList;
      try {
        rules = sheet.cssRules;
      } catch {
        continue; // another site's stylesheet (the web fonts): not readable, and not ours
      }
      if (seen.get(sheet) === rules.length) continue;
      seen.set(sheet, rules.length);
      added += solidRules(rules as unknown as ArrayLike<RuleLike>).join("\n");
    }
    if (added) out.textContent += `\n${added}`;
    // Last in the head, so its rules win over the ones they copy.
    if (out.nextSibling) doc.head.appendChild(out);
  };

  copy();
  // Styles for other screens arrive later, as their code is loaded.
  new MutationObserver((records) => {
    for (const record of records) {
      record.addedNodes.forEach((node) => {
        if (node instanceof HTMLLinkElement) node.addEventListener("load", copy, { once: true });
      });
    }
    copy();
  }).observe(doc.head, { childList: true });
}
