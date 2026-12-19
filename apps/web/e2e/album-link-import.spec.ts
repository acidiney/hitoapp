import { randomUUID } from "node:crypto";
import { expect, test, type Page } from "@playwright/test";
import { playlistFixture } from "./fixtures/playlist";
import { settled } from "./fixtures/settled";
import type { Schema } from "../src/shared/schema";

async function shot(page: Page, name: string) {
  const directory = process.env.ALBUM_LINK_IMPORT_SHOTS;
  if (!directory) return;
  await page.emulateMedia({ colorScheme: "dark" });
  for (const [size, viewport] of [
    ["desktop", { width: 1280, height: 900 }],
    ["phone", { width: 390, height: 844 }],
  ] as const) {
    await page.setViewportSize(viewport);
    await settled(page);
    await page.screenshot({ path: `${directory}/${name}-${size}.png` });
  }
  await page.setViewportSize({ width: 1280, height: 900 });
}

test("an album link imports from Albums and from Search, and lands on its playlist", async ({
  page,
  baseURL,
}) => {
  if (!baseURL)
    throw new Error("The isolated e2e server URL must be configured");
  const fixture = await playlistFixture();
  const headers = { "x-hito-request": "1", origin: new URL(baseURL).origin };
  const errors: string[] = [];
  const copies: string[] = [];
  let service: Schema<"PluginService"> | null = null;
  let connection: Schema<"PluginInstallation"> | null = null;
  page.on("pageerror", (error) => errors.push(error.message));
  try {
    await page.goto("/library");
    await expect(
      page.getByRole("heading", { name: "Your library", exact: true }),
    ).toBeVisible();
    const offered = await page.request.post("/api/v1/plugins/services", {
      headers,
      data: {
        name: `${fixture.prefix} Spotify albums`,
        base_url: fixture.address,
      } satisfies Schema<"OfferPluginService">,
    });
    expect(offered.status()).toBe(201);
    service = await offered.json();
    if (!service)
      throw new Error("Offering the fixture must return its service");
    const installed = await page.request.post("/api/v1/plugins", {
      headers,
      data: {
        service_id: service.id,
        service_revision: service.revision,
        bearer_token: fixture.token,
      } satisfies Schema<"InstallPlugin">,
    });
    expect(installed.status()).toBe(201);
    connection = await installed.json();
    if (!connection)
      throw new Error("Connecting the fixture must return its installation");

    await page.goto("/albums");
    await expect(
      page.getByRole("heading", { name: "Albums", exact: true }),
    ).toBeVisible();
    await shot(page, "albums-heading");
    await page.getByRole("button", { name: "Import from a link" }).click();
    const dialog = page.getByRole("dialog", { name: "Import an album" });
    await expect(dialog).toBeVisible();
    const field = dialog.getByRole("textbox", {
      name: "Album link or identifier",
    });
    await field.fill(fixture.albumReference);
    await expect(
      dialog.getByText(
        "Album link recognised. Hito adds it to your playlists.",
      ),
    ).toBeVisible();
    await expect(dialog.getByRole("radio", { name: /^Copy/ })).toBeChecked();
    await shot(page, "albums-import-dialog");
    const imported = page.waitForResponse(
      (response) =>
        new URL(response.url()).pathname ===
          `/api/v1/plugins/${connection?.id}/playlists/import` &&
        response.request().method() === "POST",
    );
    await dialog
      .getByRole("button", { name: "Import a copy", exact: true })
      .click();
    const response = await imported;
    expect(response.status()).toBe(200);
    const receipt: Schema<"PlaylistImportReceipt"> = await response.json();
    copies.push(receipt.playlist_id);
    await expect(page).toHaveURL(
      new URL(`/playlists/${receipt.playlist_id}`, baseURL).href,
    );
    await expect(
      page.getByRole("heading", { name: fixture.detail.name, exact: true }),
    ).toBeVisible();

    await page.goto("/search");
    const search = page.getByRole("searchbox", { name: "Search" });
    await search.fill(fixture.albumReference);
    const hint = page.getByRole("status").filter({ hasText: "album link" });
    await expect(hint.getByText("Spotify album link")).toBeVisible();
    await expect(hint.getByText("Import it as a playlist")).toBeVisible();
    await shot(page, "search-album-hint");
    await search.press("Enter");
    const fromSearch = page.getByRole("dialog", { name: "Import an album" });
    await expect(fromSearch).toBeVisible();
    await expect(
      fromSearch.getByRole("textbox", { name: "Album link or identifier" }),
    ).toHaveValue(fixture.albumReference);
    await fromSearch.getByRole("button", { name: "Cancel" }).click();
    await expect(fromSearch).toBeHidden();
    await expect(page).toHaveURL(new URL("/search", baseURL).href);
    expect(errors).toEqual([]);
  } finally {
    try {
      if (connection)
        await page.request.delete(`/api/v1/plugins/${connection.id}`, {
          headers,
          data: { revision: connection.revision },
        });
      if (copies.length)
        await page.request.post("/api/v1/sync", {
          headers,
          data: {
            device_id: "album-link-import-e2e-cleanup",
            operations: copies.map((playlist_id) => ({
              id: randomUUID(),
              action: { kind: "playlist_delete", playlist_id },
            })),
          } satisfies Schema<"SyncBatch">,
        });
      if (service)
        await page.request.delete(`/api/v1/plugins/services/${service.id}`, {
          headers,
          data: { revision: service.revision },
        });
    } finally {
      await fixture.close();
    }
  }
});
