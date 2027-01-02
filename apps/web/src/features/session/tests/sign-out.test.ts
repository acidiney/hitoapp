import { createElement, type ReactNode } from "react";
import { act, renderHook } from "@testing-library/react";
import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { NoticeProvider } from "../../../shared/ui/Notices";
import {
  clearRecent,
  readRecent,
  writeRecent,
} from "../../search/model/recentStorage";
import { sessionApi } from "../api/sessionApi";
import { useSignOut } from "../hooks/useSignOut";

vi.mock("@inertiajs/react", () => ({ router: { clearHistory: vi.fn() } }));
vi.mock("../api/sessionApi", () => ({ sessionApi: { signOut: vi.fn() } }));

const replace = vi.fn();
const wrapper = ({ children }: { children: ReactNode }) =>
  createElement(NoticeProvider, null, children);

beforeEach(() => {
  replace.mockClear();
  vi.stubGlobal("location", { ...window.location, replace });
  writeRecent("alice", "[]");
  writeRecent("bruno", "[]");
});
afterEach(() => {
  clearRecent("alice");
  clearRecent("bruno");
  vi.unstubAllGlobals();
});

test("signing out clears that account's recent searches and no one else's", async () => {
  vi.mocked(sessionApi.signOut).mockResolvedValue(undefined);
  const { result } = renderHook(() => useSignOut("alice", () => {}), {
    wrapper,
  });
  await act(() => result.current.signOut());
  expect(readRecent("alice")).toBeNull();
  expect(readRecent("bruno")).toBe("[]");
  expect(replace).toHaveBeenCalledWith("/");
});

test("a sign-out that fails keeps the recent searches", async () => {
  vi.mocked(sessionApi.signOut).mockRejectedValue(new Error("Offline"));
  const { result } = renderHook(() => useSignOut("alice", () => {}), {
    wrapper,
  });
  await act(() => result.current.signOut());
  expect(readRecent("alice")).toBe("[]");
  expect(replace).not.toHaveBeenCalled();
});
