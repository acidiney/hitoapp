import { expect, test, type Page } from "@playwright/test";

test.use({ storageState: { cookies: [], origins: [] } });

async function visit(page: Page) {
  await page.goto("/");
  await expect(
    page.getByRole("heading", { name: "Sign in", exact: true }),
  ).toBeVisible();
  return page.evaluate(() =>
    (performance.getEntriesByType("resource") as PerformanceResourceTiming[])
      .map((entry) => ({
        path: new URL(entry.name).pathname,
        downloaded: entry.transferSize,
      }))
      .filter((entry) => /^\/assets\/.*\.(js|css)$/.test(entry.path)),
  );
}

test("a second visit runs the app from the browser's own copy", async ({
  page,
}) => {
  const first = await visit(page);
  const paths = first.map((file) => file.path);
  expect(paths).toContain("/assets/app.css");
  expect(paths.filter((path) => path === "/assets/app.js")).toHaveLength(1);
  for (const file of first)
    expect(file.downloaded, file.path).toBeGreaterThan(0);

  const second = await visit(page);
  expect(second.map((file) => file.path).sort()).toEqual([...paths].sort());
  for (const file of second) expect(file.downloaded, file.path).toBe(0);
});
