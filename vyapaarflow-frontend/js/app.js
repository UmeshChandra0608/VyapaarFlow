import { fetchHealth, getApiBaseUrl, setApiBaseUrl } from "./api.js";

const elements = {
    sidebar: document.getElementById("sidebar"),
    mobileMenuBtn: document.getElementById("mobileMenuBtn"),
    apiBaseInput: document.getElementById("apiBaseInput"),
    saveApiBaseBtn: document.getElementById("saveApiBaseBtn"),
    checkHealthBtn: document.getElementById("checkHealthBtn"),
    topbarStatusBadge: document.getElementById("topbarStatusBadge"),
    backendStatusValue: document.getElementById("backendStatusValue"),
    dbStatusValue: document.getElementById("dbStatusValue"),
    dbNameValue: document.getElementById("dbNameValue"),
    dbVersionValue: document.getElementById("dbVersionValue"),
    javaVersionValue: document.getElementById("javaVersionValue"),
    lastCheckedValue: document.getElementById("lastCheckedValue"),
    healthMessageBanner: document.getElementById("healthMessageBanner")
};

function setBadge(element, text, variant) {
    element.textContent = text;
    element.className = `badge badge-${variant}`;
}

async function runHealthCheck() {
    elements.checkHealthBtn.disabled = true;
    setBadge(elements.topbarStatusBadge, "Checking API...", "neutral");
    elements.healthMessageBanner.textContent = `Contacting ${getApiBaseUrl()}/api/health ...`;

    try {
        const response = await fetchHealth();
        const data = response.data;
        const isUp = data?.status === "UP";

        setBadge(
            elements.topbarStatusBadge,
            isUp ? "Backend & MySQL Connected" : "Backend Up (DB Attention Needed)",
            isUp ? "success" : "warning"
        );

        elements.backendStatusValue.textContent = data?.status || "UNKNOWN";
        elements.dbStatusValue.textContent = data?.databaseStatus || "UNKNOWN";
        elements.dbNameValue.textContent = data?.databaseName || "-";
        elements.dbVersionValue.textContent = data?.databaseVersion || "-";
        elements.javaVersionValue.textContent = data?.javaVersion || "-";
        elements.lastCheckedValue.textContent = new Date().toLocaleTimeString();
        elements.healthMessageBanner.textContent = response.message;
    } catch (error) {
        setBadge(elements.topbarStatusBadge, "Backend Unreachable", "danger");
        elements.backendStatusValue.textContent = "OFFLINE";
        elements.dbStatusValue.textContent = "UNKNOWN";
        elements.dbNameValue.textContent = "-";
        elements.dbVersionValue.textContent = "-";
        elements.javaVersionValue.textContent = "-";
        elements.lastCheckedValue.textContent = new Date().toLocaleTimeString();
        elements.healthMessageBanner.textContent =
            `Could not reach ${getApiBaseUrl()}/api/health (${error.message}). Make sure the Spring Boot backend is running on port 8080.`;
    } finally {
        elements.checkHealthBtn.disabled = false;
    }
}

function init() {
    elements.apiBaseInput.value = getApiBaseUrl();

    elements.checkHealthBtn.addEventListener("click", runHealthCheck);

    elements.saveApiBaseBtn.addEventListener("click", () => {
        const updated = setApiBaseUrl(elements.apiBaseInput.value);
        elements.apiBaseInput.value = updated;
        runHealthCheck();
    });

    if (elements.mobileMenuBtn) {
        elements.mobileMenuBtn.addEventListener("click", () => {
            elements.sidebar.classList.toggle("open");
        });
    }

    runHealthCheck();
}

document.addEventListener("DOMContentLoaded", init);
