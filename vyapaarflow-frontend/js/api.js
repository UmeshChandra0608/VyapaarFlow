const STORAGE_KEY_API_BASE = "vyapaarflow_api_base_url";
const STORAGE_KEY_TOKEN = "vyapaarflow_auth_token";
const STORAGE_KEY_SESSION = "vyapaarflow_auth_session";
const FALLBACK_FILE_API_BASE = "http://localhost:8080";

function getDefaultApiBase() {
    if (typeof window !== "undefined" &&
            (window.location.protocol === "http:" || window.location.protocol === "https:")) {
        return window.location.origin;
    }
    return FALLBACK_FILE_API_BASE;
}

export function getApiBaseUrl() {
    const saved = localStorage.getItem(STORAGE_KEY_API_BASE);
    const base = saved && saved.trim() ? saved.trim() : getDefaultApiBase();
    return base.replace(/\/+$/, "");
}

export function setApiBaseUrl(url) {
    const cleaned = (url || getDefaultApiBase()).trim().replace(/\/+$/, "");
    localStorage.setItem(STORAGE_KEY_API_BASE, cleaned);
    return cleaned;
}

export function getAuthToken() {
    return localStorage.getItem(STORAGE_KEY_TOKEN);
}

export function getSavedSession() {
    try {
        const raw = localStorage.getItem(STORAGE_KEY_SESSION);
        return raw ? JSON.parse(raw) : null;
    } catch {
        return null;
    }
}

export function saveAuthSession(authData) {
    if (authData?.token) {
        localStorage.setItem(STORAGE_KEY_TOKEN, authData.token);
    }
    localStorage.setItem(STORAGE_KEY_SESSION, JSON.stringify({
        user: authData.user,
        business: authData.business
    }));
}

export function clearAuthSession() {
    localStorage.removeItem(STORAGE_KEY_TOKEN);
    localStorage.removeItem(STORAGE_KEY_SESSION);
}

export async function apiRequest(path, options = {}) {
    const url = `${getApiBaseUrl()}${path}`;
    const token = getAuthToken();
    const isFormData = typeof FormData !== "undefined" && options.body instanceof FormData;
    const headers = {
        "Accept": "application/json",
        ...(!isFormData && options.body ? { "Content-Type": "application/json" } : {}),
        ...(token && !options.skipAuth ? { "Authorization": `Bearer ${token}` } : {}),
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
        let errMessage = payload?.message || `Request failed with status ${response.status}`;
        if (payload?.data && typeof payload.data === "object") {
            const details = Object.values(payload.data).join("; ");
            if (details) {
                errMessage = `${errMessage}: ${details}`;
            }
        }
        const error = new Error(errMessage);
        error.status = response.status;
        error.payload = payload;
        throw error;
    }

    return payload;
}

// Health
export const fetchHealth = () => apiRequest("/api/health", { method: "GET", skipAuth: true });

// Auth & Business
export const registerBusiness = (body) =>
    apiRequest("/api/auth/register", { method: "POST", body: JSON.stringify(body), skipAuth: true });

export const loginUser = (body) =>
    apiRequest("/api/auth/login", { method: "POST", body: JSON.stringify(body), skipAuth: true });

export const logoutUser = () =>
    apiRequest("/api/auth/logout", { method: "POST" });

export const requestForgotPassword = (email) =>
    apiRequest("/api/auth/forgot-password", { method: "POST", body: JSON.stringify({ email }), skipAuth: true });

export const resetPasswordWithToken = (body) =>
    apiRequest("/api/auth/reset-password", { method: "POST", body: JSON.stringify(body), skipAuth: true });

export const fetchCurrentUser = () =>
    apiRequest("/api/auth/me", { method: "GET" });

export const fetchBusinessProfile = () =>
    apiRequest("/api/business/profile", { method: "GET" });

export const updateBusinessProfile = (body) =>
    apiRequest("/api/business/profile", { method: "PUT", body: JSON.stringify(body) });

export const fetchBusinessSettings = () =>
    apiRequest("/api/business/settings", { method: "GET" });

export const updateBusinessSettings = (body) =>
    apiRequest("/api/business/settings", { method: "PUT", body: JSON.stringify(body) });

// Owner Payment QR & Customer Reminders
export const fetchPaymentQr = () =>
    apiRequest("/api/business/payment-qr", { method: "GET" });

export const updatePaymentQrMeta = (body) =>
    apiRequest("/api/business/payment-qr/meta", { method: "PUT", body: JSON.stringify(body) });

export const uploadPaymentQrFile = (file) => {
    const fd = new FormData();
    fd.append("file", file);
    return apiRequest("/api/business/payment-qr", { method: "POST", body: fd });
};

export const removePaymentQr = () =>
    apiRequest("/api/business/payment-qr", { method: "DELETE" });

export const fetchCustomerReminders = () =>
    apiRequest("/api/reminders", { method: "GET" });

export const fetchNotificationChannels = () =>
    apiRequest("/api/reminders/channels", { method: "GET" });

export const approveCustomerReminder = (id) =>
    apiRequest(`/api/reminders/${id}/approve`, { method: "POST" });

export const dismissCustomerReminder = (id) =>
    apiRequest(`/api/reminders/${id}/dismiss`, { method: "POST" });

export const markReminderManuallyShared = (id) =>
    apiRequest(`/api/reminders/${id}/mark-shared`, { method: "POST" });

export const sendCustomerReminder = (id, channel, recipientContact) =>
    apiRequest(`/api/reminders/${id}/send`, {
        method: "POST",
        body: JSON.stringify({ channel, recipientContact })
    });

// AI Business Intelligence
export const fetchAiStatus = () =>
    apiRequest("/api/ai/status", { method: "GET" });

export const fetchAiOverview = () =>
    apiRequest("/api/ai/overview", { method: "GET" });

export const askAiAssistant = (question) =>
    apiRequest("/api/ai/chat", { method: "POST", body: JSON.stringify({ question }) });

export const fetchAiHistory = () =>
    apiRequest("/api/ai/history", { method: "GET" });

// Agentic AI Automation
export const fetchAgents = () =>
    apiRequest("/api/agents", { method: "GET" });

export const fetchAgentTasks = () =>
    apiRequest("/api/agents/tasks", { method: "GET" });

export const runAgent = (agentType) =>
    apiRequest(`/api/agents/${agentType}/run`, { method: "POST" });

export const pauseAgent = (agentType) =>
    apiRequest(`/api/agents/${agentType}/pause`, { method: "POST" });

export const resumeAgent = (agentType) =>
    apiRequest(`/api/agents/${agentType}/resume`, { method: "POST" });

export const approveAgentTask = (taskId) =>
    apiRequest(`/api/agents/tasks/${taskId}/approve`, { method: "POST" });

export const dismissAgentTask = (taskId) =>
    apiRequest(`/api/agents/tasks/${taskId}/dismiss`, { method: "POST" });

// Categories & Products
export const fetchCategories = () =>
    apiRequest("/api/categories", { method: "GET" });

export const createCategory = (body) =>
    apiRequest("/api/categories", { method: "POST", body: JSON.stringify(body) });

export const fetchProducts = (params = {}) => {
    const qs = new URLSearchParams();
    if (params.search) qs.set("search", params.search);
    if (params.categoryId) qs.set("categoryId", params.categoryId);
    if (params.lowStockOnly) qs.set("lowStockOnly", "true");
    const suffix = qs.toString() ? `?${qs.toString()}` : "";
    return apiRequest(`/api/products${suffix}`, { method: "GET" });
};

export const fetchProductById = (id) =>
    apiRequest(`/api/products/${id}`, { method: "GET" });

export const createProduct = (body) =>
    apiRequest("/api/products", { method: "POST", body: JSON.stringify(body) });

export const updateProduct = (id, body) =>
    apiRequest(`/api/products/${id}`, { method: "PUT", body: JSON.stringify(body) });

export const deactivateProduct = (id) =>
    apiRequest(`/api/products/${id}`, { method: "DELETE" });

// Inventory
export const fetchInventoryMovements = () =>
    apiRequest("/api/inventory/movements", { method: "GET" });

export const adjustInventoryStock = (body) =>
    apiRequest("/api/inventory/adjustments", { method: "POST", body: JSON.stringify(body) });

// Customers & Suppliers
export const fetchCustomers = () =>
    apiRequest("/api/customers", { method: "GET" });

export const createCustomer = (body) =>
    apiRequest("/api/customers", { method: "POST", body: JSON.stringify(body) });

export const fetchCustomerLedger = (id) =>
    apiRequest(`/api/customers/${id}/ledger`, { method: "GET" });

export const fetchSuppliers = () =>
    apiRequest("/api/suppliers", { method: "GET" });

export const createSupplier = (body) =>
    apiRequest("/api/suppliers", { method: "POST", body: JSON.stringify(body) });

export const fetchSupplierLedger = (id) =>
    apiRequest(`/api/suppliers/${id}/ledger`, { method: "GET" });

// Purchases & Sales
export const fetchPurchases = () =>
    apiRequest("/api/purchases", { method: "GET" });

export const createPurchase = (body) =>
    apiRequest("/api/purchases", { method: "POST", body: JSON.stringify(body) });

export const fetchSales = () =>
    apiRequest("/api/sales", { method: "GET" });

export const createSale = (body) =>
    apiRequest("/api/sales", { method: "POST", body: JSON.stringify(body) });

export const fetchSaleInvoice = (id) =>
    apiRequest(`/api/sales/${id}/invoice`, { method: "GET" });

// Payments & Expenses
export const fetchPayments = () =>
    apiRequest("/api/payments", { method: "GET" });

export const recordPayment = (body) =>
    apiRequest("/api/payments", { method: "POST", body: JSON.stringify(body) });

export const fetchOutstandingSummary = () =>
    apiRequest("/api/payments/outstanding", { method: "GET" });

export const fetchExpenses = () =>
    apiRequest("/api/expenses", { method: "GET" });

export const createExpense = (body) =>
    apiRequest("/api/expenses", { method: "POST", body: JSON.stringify(body) });

// Analytics & Reports
export const fetchDashboardAnalytics = () =>
    apiRequest("/api/analytics/dashboard", { method: "GET" });

export const fetchAnalyticsGraphs = (range = "30d") =>
    apiRequest(`/api/analytics/graphs?range=${encodeURIComponent(range)}`, { method: "GET" });

export const requestAiChartAnalysis = (question, range = "30d") =>
    apiRequest("/api/analytics/ai-chart", {
        method: "POST",
        body: JSON.stringify({ question, range })
    });

