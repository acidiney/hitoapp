import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { expect, test } from "vitest";

const styles = join(import.meta.dirname, "../../styles");

test("no style asks which labels an element contains, so a new label never restyles the page", () => {
  const asking = readdirSync(styles)
    .filter((name) => name.endsWith(".css"))
    .flatMap((name) =>
      [
        ...readFileSync(join(styles, name), "utf8").matchAll(
          /:has\([^{]*\[aria-label\b[^{]*\{/g,
        ),
      ].map(([rule]) => `${name} ${rule}`),
    );
  expect(asking).toEqual([]);
});
