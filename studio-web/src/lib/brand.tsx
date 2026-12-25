// The colours of branding.yml (<primary>, <accent>, <brand>...), so a preview has the colours players see.
import { createContext, useContext, type ReactNode } from "react";
import { parse } from "yaml";

export type Brand = { colours: Record<string, string>; gradients: Record<string, string[]> };
const HEX = /^#[0-9a-f]{6}$/i;

/** The colours branding.yml ships with. */
export const USUAL: Brand = {
  colours: { primary: "#FFAA00", "primary-dark": "#C77F00", "primary-light": "#FFC94D", highlight: "#FFE3A3", background: "#15171D", surface: "#252934", text: "#E8E8E8", muted: "#9AA0AE", accent: "#F5B841", success: "#3DDC84", info: "#4FC3F7", error: "#FF5555" },
  gradients: { brand: ["#FFAA00", "#FFD37A", "#FFAA00"], prestige: ["#F5B841", "#FFE08A", "#F5B841"] },
};

export function readBrand(text: string): Brand {
  try {
    const y = parse(text) ?? {}, colours = { ...USUAL.colours }, gradients = { ...USUAL.gradients };
    for (const [k, v] of Object.entries(y.colors ?? {})) if (HEX.test(String(v))) colours[k] = String(v);
    for (const [k, v] of Object.entries(y.gradients ?? {})) if (Array.isArray(v)) {
      const stops = v.map((s) => (HEX.test(String(s)) ? String(s) : colours[String(s)])).filter(Boolean);
      if (stops.length > 1) gradients[k] = stops;
    }
    return { colours, gradients };
  } catch {
    return USUAL;
  }
}

const Context = createContext<Brand>(USUAL);
export const useBrand = () => useContext(Context);
export const BrandProvider = ({ brand, children }: { brand: Brand; children: ReactNode }) => <Context.Provider value={brand}>{children}</Context.Provider>;
