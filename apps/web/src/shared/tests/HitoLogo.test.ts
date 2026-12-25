import { createElement } from "react";
import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";
import { HitoLogo, HitoMark } from "../brand/HitoLogo";

test("the logo is the supplied image, 20 px tall, with a dark-scheme source", () => {
  const { container } = render(createElement(HitoLogo));
  const image = screen.getByRole("img", { name: "hito" });
  expect(image.getAttribute("height")).toBe("20");
  expect(image.getAttribute("src")).toMatch(/hito-logo-on-light/);
  const dark = container.querySelector("source");
  expect(dark?.getAttribute("media")).toBe("(prefers-color-scheme: dark)");
  expect(dark?.getAttribute("srcset")).toMatch(/hito-logo(?!-on-light)/);
  expect(container.querySelector("[data-ring]")).toBeNull();
});

test("a panel that is always dark uses the dark logo only", () => {
  const { container } = render(
    createElement(HitoLogo, { height: 20, alwaysDark: true }),
  );
  const image = screen.getByRole("img", { name: "hito" });
  expect(image.getAttribute("height")).toBe("20");
  expect(image.getAttribute("src")).not.toMatch(/on-light/);
  expect(container.querySelector("source")).toBeNull();
});

test("a logo that gives way to the mark on phones offers both schemes", () => {
  const { container } = render(createElement(HitoLogo, { markOnPhones: true }));
  const sources = [...container.querySelectorAll("source")].map((source) => [
    source.getAttribute("media"),
    source.getAttribute("srcset")?.match(/hito-[a-z-]+/)?.[0],
  ]);
  expect(sources).toEqual([
    [
      "(max-width: 640px) and (prefers-color-scheme: dark)",
      expect.stringMatching(/^hito-mark(?!-on-light)/),
    ],
    ["(max-width: 640px)", expect.stringMatching(/^hito-mark-on-light/)],
    [
      "(prefers-color-scheme: dark)",
      expect.stringMatching(/^hito-logo(?!-on-light)/),
    ],
  ]);
  expect(screen.getByRole("img", { name: "hito" }).getAttribute("src")).toMatch(
    /hito-logo-on-light/,
  );
});

test("the mark alone is 32 px tall", () => {
  render(createElement(HitoMark));
  const image = screen.getByRole("img", { name: "hito" });
  expect(image.getAttribute("height")).toBe("32");
  expect(image.getAttribute("src")).toMatch(/hito-mark/);
});
