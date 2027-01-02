import { expect, test } from "@playwright/test";

const headers = (baseURL: string) => ({
  "x-hito-request": "1",
  origin: new URL(baseURL).origin,
});

test("an empty search lists what the listener opened before, plays it again and lets them remove it", async ({
  page,
  baseURL,
}) => {
  await page.goto("/home");
  const libraries = await (await page.request.get("/api/v1/libraries")).json();
  const shared = libraries.find(
    (library: { personal?: boolean }) => !library.personal,
  );
  const connected = await page.request.post(
    `/api/v1/libraries/${shared.id}/folders`,
    {
      headers: headers(baseURL!),
      data: {
        directory: { directory_id: "fixture-music", components: [] },
        name: "Music",
      },
    },
  );
  expect([201, 409]).toContain(connected.status());
  await expect
    .poll(
      async () =>
        (
          await (
            await page.request.get(
              "/api/v1/recordings?q=Fixture%20440%20Hz&limit=1",
            )
          ).json()
        ).total,
      { timeout: 30000 },
    )
    .toBeGreaterThanOrEqual(1);

  await page.goto("/search");
  await expect(
    page.getByText("Search your library and connected services"),
  ).toBeVisible();
  const field = page.getByRole("searchbox", { name: "Search", exact: true });
  await field.fill("Fixture 440 Hz");
  await page
    .getByRole("region", { name: "Tracks" })
    .getByRole("button", { name: "Play Fixture 440 Hz", exact: true })
    .first()
    .click();
  await expect(
    page.getByRole("button", { name: "Pause", exact: true }),
  ).toBeVisible();

  await page.getByRole("button", { name: "Clear search" }).click();
  const recent = page.getByRole("region", { name: "Recent searches" });
  const again = recent.getByRole("button", { name: /^Play Fixture 440 Hz/ });
  await expect(again).toBeVisible();

  await page.reload();
  await again.click();
  await expect(
    page.getByRole("button", { name: "Pause", exact: true }),
  ).toBeVisible();

  await recent
    .getByRole("button", {
      name: "Remove Fixture 440 Hz from recent searches",
    })
    .click();
  await expect(recent).toHaveCount(0);
  await expect(
    page.getByText("Search your library and connected services"),
  ).toBeVisible();
});
