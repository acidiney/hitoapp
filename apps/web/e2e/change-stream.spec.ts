import { randomUUID } from "node:crypto";
import { expect, test } from "@playwright/test";
import { enterAdmin, sharedAdminSession } from "./fixtures/admin-session";
import { createPlaylist } from "./fixtures/playlist-dialogs";
import { enterEditMode } from "./fixtures/playlist-edit";
import type { Schema } from "../src/shared/schema";

test("a playlist created and renamed on one page appears on another page of the same account without a reload", async ({
  page: writer,
}) => {
  if (!sharedAdminSession) await enterAdmin(writer);
  const reader = await writer.context().newPage();
  const suffix = randomUUID().slice(0, 8);
  const name = `Stream ${suffix}`;
  const renamed = `Stream renamed ${suffix}`;

  await reader.goto("/library");
  await expect(
    reader.getByRole("heading", { name: "Your library", exact: true }),
  ).toBeVisible();
  const streams = reader.waitForRequest((request) =>
    request.url().endsWith("/api/v1/changes/events"),
  );
  await reader.reload();
  await streams;
  await reader.evaluate(() => {
    (window as unknown as { loadMarker: string }).loadMarker = "same-load";
  });
  const sidebar = reader.locator(".sidebar-playlists");

  await writer.goto("/playlists");
  await createPlaylist(writer, name);
  await expect(sidebar.getByRole("link", { name })).toBeVisible();

  await writer
    .locator(".sidebar-playlists")
    .getByRole("link", { name })
    .click();
  await enterEditMode(writer);
  await writer.getByRole("textbox", { name: "Name" }).fill(renamed);
  await writer
    .getByRole("button", { name: "Done editing", exact: true })
    .click();
  await expect(
    writer.getByRole("heading", { name: renamed, exact: true }),
  ).toBeVisible();

  await expect(sidebar.getByRole("link", { name: renamed })).toBeVisible();
  await expect(sidebar.getByRole("link", { name, exact: true })).toHaveCount(0);
  expect(
    await reader.evaluate(
      () => (window as unknown as { loadMarker?: string }).loadMarker,
    ),
  ).toBe("same-load");
});

test("a like on one page fills the heart and joins the liked tracks on other pages without a reload", async ({
  page: writer,
  baseURL,
}) => {
  if (!sharedAdminSession) await enterAdmin(writer);
  const listed = await writer.request.get("/api/v1/recordings?limit=1");
  expect(listed.status()).toBe(200);
  const recording: Schema<"Recording"> = (await listed.json()).items[0];
  const cleared = await writer.request.post("/api/v1/sync", {
    headers: { "x-hito-request": "1", origin: new URL(baseURL!).origin },
    data: {
      device_id: "change-stream-e2e",
      operations: [
        {
          id: randomUUID(),
          action: {
            kind: "like_set",
            recording_id: recording.id,
            liked: false,
          },
        },
      ],
    },
  });
  expect(cleared.status()).toBe(200);
  const reader = await writer.context().newPage();
  const likes = await writer.context().newPage();
  for (const [page, path] of [
    [writer, `/recordings/${recording.id}`],
    [reader, `/recordings/${recording.id}`],
    [likes, "/likes"],
  ] as const) {
    const stream = page.waitForRequest((request) =>
      request.url().endsWith("/api/v1/changes/events"),
    );
    await page.goto(path);
    await stream;
  }
  const heart = (page: typeof writer, name: "Like" | "Unlike") =>
    page.locator(".track-header").getByRole("button", {
      name: `${name} ${recording.title}`,
      exact: true,
    });
  const row = likes
    .locator("#main")
    .getByRole("button", { name: `Unlike ${recording.title}`, exact: true });
  await expect(heart(reader, "Like")).toBeVisible();
  await expect(row).toHaveCount(0);

  await heart(writer, "Like").click();
  await expect(heart(writer, "Unlike")).toBeVisible();
  await expect(heart(reader, "Unlike")).toBeVisible();
  await expect(row).toBeVisible();

  await row.click();
  await expect(row).toHaveCount(0);
  await expect(heart(writer, "Like")).toBeVisible();
  await expect(heart(reader, "Like")).toBeVisible();
});
