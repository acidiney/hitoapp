import logoOnDark from "./hito-logo.svg?no-inline";
import logoOnLight from "./hito-logo-on-light.svg?no-inline";
import markOnDark from "./hito-mark.svg?no-inline";
import markOnLight from "./hito-mark-on-light.svg?no-inline";

const darkScheme = "(prefers-color-scheme: dark)";
const phone = "(max-width: 640px)";

export function HitoLogo({
  height = 20,
  alwaysDark = false,
  markOnPhones = false,
}: {
  height?: number;
  alwaysDark?: boolean;
  markOnPhones?: boolean;
}) {
  if (alwaysDark)
    return (
      <picture className="hito-logo">
        <img src={logoOnDark} alt="hito" height={height} />
      </picture>
    );
  return (
    <picture className="hito-logo">
      {markOnPhones && (
        <>
          <source media={`${phone} and ${darkScheme}`} srcSet={markOnDark} />
          <source media={phone} srcSet={markOnLight} />
        </>
      )}
      <source media={darkScheme} srcSet={logoOnDark} />
      <img src={logoOnLight} alt="hito" height={height} />
    </picture>
  );
}

export function HitoMark({ height = 32 }: { height?: number }) {
  return (
    <picture className="hito-mark">
      <source media={darkScheme} srcSet={markOnDark} />
      <img src={markOnLight} alt="hito" height={height} />
    </picture>
  );
}
