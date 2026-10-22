import type { CapacitorConfig } from "@capacitor/cli";

const config: CapacitorConfig = {
  appId: "io.github.matchaparfait.classcue.android",
  appName: "ClassCue-AI-Android",
  webDir: "dist",
  server: { androidScheme: "https", hostname: "localhost" },
  android: { allowMixedContent: false },
};
export default config;
