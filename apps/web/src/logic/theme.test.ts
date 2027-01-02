import { readFile } from "node:fs/promises";
import { expect, test } from "bun:test";

import {
  emitTokensKotlin,
  parseColor,
  parseShadow,
  parseThemes,
  ratio,
} from "../../../../scripts/themeTokens.ts";

const CSS_URL = new URL("../theme/tokens.css", import.meta.url);
const KT_URL = new URL(
  "../../../android/design/src/main/kotlin/com/qala/design/Tokens.kt",
  import.meta.url,
);
const HEX = /^#([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/;

const PAIRS: Array<[string, string, string]> = [
  ["light", "fg", "bg"],
  ["light", "fg-secondary", "bg"],
  ["light", "fg-muted", "bg"],
  ["light", "fg", "bg-surface"],
  ["light", "fg-secondary", "bg-surface"],
  ["light", "fg-muted", "bg-surface"],
  ["light", "accent", "bg"],
  ["light", "accent", "bg-surface"],
  ["light", "danger", "bg"],
  ["light", "success", "bg"],
  ["light", "note-ink", "note"],
  ["light", "on-accent", "accent"],
  ["dark", "fg", "bg"],
  ["dark", "fg-secondary", "bg"],
  ["dark", "fg-muted", "bg"],
  ["dark", "fg", "bg-surface"],
  ["dark", "fg-secondary", "bg-surface"],
  ["dark", "fg-muted", "bg-surface"],
  ["dark", "accent", "bg"],
  ["dark", "accent", "bg-surface"],
  ["dark", "danger", "bg"],
  ["dark", "success", "bg"],
  ["dark", "note-ink", "note"],
  ["dark", "on-accent", "accent"],
];

test("theme text/background pairs meet WCAG 4.5", async () => {
  const { light, dark } = parseThemes(await readFile(CSS_URL, "utf8"));
  const themes: Record<string, Map<string, string>> = { light, dark };
  const failures: string[] = [];
  for (const [theme, text, bgName] of PAIRS) {
    const t = themes[theme].get(text);
    const b = themes[theme].get(bgName);
    if (!t || !b || !HEX.test(t) || !HEX.test(b)) {
      failures.push(`${theme}: --${text}=${t} / --${bgName}=${b} invalid`);
      continue;
    }
    const r = ratio(t, b);
    if (r < 4.5) failures.push(`${theme}: --${text} on --${bgName} = ${r.toFixed(2)}`);
  }
  expect(failures).toEqual([]);
});

test("Tokens.kt is up to date with tokens.css and invalid CSS tokens are rejected", async () => {
  const css = await readFile(CSS_URL, "utf8");
  const current = await readFile(KT_URL, "utf8").catch(() => "");
  expect(current, "Tokens.kt is stale; run `bun run gen:android`").toBe(
    emitTokensKotlin(css),
  );
  const { light } = parseThemes(css);
  expect(() => parseColor("hsl(10 20% 30%)")).toThrow();
  expect(() => parseShadow("0 2px 8px 0 rgba(0,0,0,.2)", light)).toThrow();
});
