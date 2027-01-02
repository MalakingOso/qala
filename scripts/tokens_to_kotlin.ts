// Generate the Android design tokens from the web ones (docs/android-native.md
// section 4): one source of truth, apps/web/src/theme/tokens.css. The parser
// and the Kotlin emit function live in themeTokens.ts so the contrast and
// staleness test (apps/web/src/logic/theme.test.ts) imports the same code.
//
//   bun run gen:android    # this script plus the icon and plate generators

import { mkdir, readFile, writeFile } from "node:fs/promises";
import { emitTokensKotlin } from "./themeTokens.ts";

const CSS = new URL("../apps/web/src/theme/tokens.css", import.meta.url);
const OUT = new URL(
  "../apps/android/design/src/main/kotlin/com/qala/design/Tokens.kt",
  import.meta.url,
);

const kotlin = emitTokensKotlin(await readFile(CSS, "utf8"));
await mkdir(new URL(".", OUT), { recursive: true });
await writeFile(OUT, kotlin);
console.log(`wrote ${OUT.pathname}`);
