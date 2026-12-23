import { defineConfig } from "vite";

/** Where the REST API and the server-side extension views live while developing. */
const backend = process.env.MC_BACKEND ?? "http://localhost:9090";

export default defineConfig({
    base: "/ui/",
    server: {
        port: 5173,
        // The stylesheets of the chat and the admin screens are read from their modules, not copied.
        fs: { allow: [".."] },
        proxy: Object.fromEntries(
            ["/api", "/admin", "/ext", "/sui-ext", "/branding"].map(path => [path, { target: backend, changeOrigin: false }]),
        ),
    },
});
