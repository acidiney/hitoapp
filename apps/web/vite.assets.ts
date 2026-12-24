export function assetFileNames({ names }: { names: string[] }): string {
  return names.some((name) => /\.(woff2|svg|png)$/.test(name))
    ? "assets/[name]-[hash][extname]"
    : "assets/app.[ext]";
}

type Emitted = {
  fileName: string;
  imports?: string[];
  dynamicImports?: string[];
};

export function oneStylesheet(bundle: Record<string, Emitted>): void {
  const sheets = Object.values(bundle)
    .map((file) => file.fileName)
    .filter((name) => name.endsWith(".css"));
  if (sheets.length !== 1 || sheets[0] !== "assets/app.css") {
    throw new Error(
      `The web build must produce one stylesheet, assets/app.css, and produced ${sheets.join(", ") || "none"}`,
    );
  }
}

export function appImportedByNothing(bundle: Record<string, Emitted>): void {
  const importers = Object.values(bundle)
    .filter(({ imports = [], dynamicImports = [] }) =>
      [...imports, ...dynamicImports].includes("assets/app.js"),
    )
    .map((file) => file.fileName);
  if (importers.length) {
    throw new Error(
      `Pages load assets/app.js with a version in its address, so an import from ${importers.join(", ")} would run the app a second time`,
    );
  }
}

export const pageLinksGuard = {
  name: "hito-page-links",
  generateBundle(_options: unknown, bundle: Record<string, Emitted>) {
    oneStylesheet(bundle);
    appImportedByNothing(bundle);
  },
};
