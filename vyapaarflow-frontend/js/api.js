const STORAGE_KEY_API_BASE = "vyapaarflow_api_base_url";
const FALLBACK_FILE_API_BASE = "http://localhost:8080";

/**
 * Resolves the default backend base URL from the current page origin when
 * served over HTTP/HTTPS, falling back to localhost:8080 for file:// usage.
 */
function getDefaultApiBase() {
    if (typeof window !== "undefined" &&
            (window.location.protocol === "http:" || window.location.protocol === "https:")) {
        return window.location.origin;
    }
    return FALLBACK_FILE_API_BASE;
}

/**
 * Returns the configured backend base URL without trailing slash.
 */
export function getApiBaseUrl() {
    const saved = localStorage.getItem(STORAGE_KEY_API_BASE);
    const base = saved && saved.trim() ? saved.trim() : getDefaultApiBase();
    return base.replace(/\/+$/, "");
}

/**
 * Persists a custom backend base URL in browser localStorage.
 */
export function setApiBaseUrl(url) {
    const cleaned = (url || getDefaultApiBase()).trim().replace(/\/+$/, "");
    localStorage.setItem(STORAGE_KEY_API_BASE, cleaned);
    return cleaned;
}

/**
 * Centralized fetch helper for all VyapaarFlow REST API requests.
 */
export async function apiRequest(path, options = {}) {
    const url = `${getApiBaseUrl()}${path}`;
    const headers = {
        "Accept": "application/json",
        ...(options.body ? { "Content-Type": "application/json" } : {}),
        ...(options.headers || {})
    };

    const response = await fetch(url, {
        ...options,
        headers
    });

    const contentType = response.headers.get("content-type") || "";
    const payload = contentType.includes("application/json")
        ? await response.json()
        : null;

    if (!response.ok) {
        const errMessage = payload?.message || `Request failed with status ${response.status}`;
        const error = new Error(errMessage);
        error.status = response.status;
        error.payload = payload;
        throw error;
    }

    return payload;
}

export async function fetchHealth() {
    return apiRequest("/api/health", { method: "GET" });
}
