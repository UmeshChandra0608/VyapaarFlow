import {
    approveAgentTask,
    approveCustomerReminder,
    askAiAssistant,
    clearAuthSession,
    dismissAgentTask,
    dismissCustomerReminder,
    fetchAgents,
    fetchAgentTasks,
    fetchAiHistory,
    fetchAiOverview,
    fetchAiStatus,
    fetchBusinessProfile,
    fetchBusinessSettings,
    fetchCurrentUser,
    fetchCustomerReminders,
    fetchHealth,
    fetchNotificationChannels,
    fetchPaymentQr,
    getApiBaseUrl,
    getAuthToken,
    getSavedSession,
    loginUser,
    logoutUser,
    markReminderManuallyShared,
    pauseAgent,
    registerBusiness,
    removePaymentQr,
    requestForgotPassword,
    resetPasswordWithToken,
    resumeAgent,
    runAgent,
    saveAuthSession,
    sendCustomerReminder,
    setApiBaseUrl,
    updateBusinessProfile,
    updateBusinessSettings,
    updatePaymentQrMeta,
    uploadPaymentQrFile
} from "./api.js";
import {
    bindErpEvents,
    formatMoney,
    loadDashboardView,
    loadFinanceView,
    loadInventoryView,
    loadPartiesView,
    loadPurchasesView,
    loadSalesView
} from "./erp.js";

const VIEW_TITLES = {
    "dashboard-view": "Dashboard & Reports",
    "ai-view": "AI Business Assistant",
    "agents-view": "Automation Agents",
    "inventory-view": "Products & Inventory",
    "sales-view": "Sales & Billing",
    "purchases-view": "Purchases",
    "parties-view": "Customers & Suppliers",
    "finance-view": "Payments & Expenses",
    "business-view": "Business & Settings",
    "health-view": "Environment & API",
    "auth-view": "Sign In & Onboarding"
};

const ALL_VIEWS = [
    "auth-view",
    "dashboard-view",
    "ai-view",
    "agents-view",
    "inventory-view",
    "sales-view",
    "purchases-view",
    "parties-view",
    "finance-view",
    "business-view",
    "health-view"
];

let activeNavView = "dashboard-view";
let currentSession = null;

const el = (id) => document.getElementById(id);

function setBadge(node, text, variant) {
    node.textContent = text;
    node.className = `badge badge-${variant}`;
}

function showFeedback(nodeId, message, type) {
    const node = el(nodeId);
    if (!node) return;
    node.textContent = message;
    node.className = `feedback-banner ${type}`;
}

function hideFeedback(nodeId) {
    const node = el(nodeId);
    if (!node) return;
    node.className = "feedback-banner hidden";
}

function isDemoSession() {
    return currentSession?.user?.email?.toLowerCase() === "demo.owner@vyapaarflow.local";
}

function updateSessionChrome() {
    const userBadge = el("topbarUserBadge");
    const demoBadge = el("topbarDemoBadge");
    const demoGuide = el("demoGuideCard");
    const sidebarLabel = el("sidebarBusinessLabel");
    const logoutBtn = el("logoutBtn");
    const demoActive = isDemoSession();

    if (demoBadge) {
        demoBadge.classList.toggle("hidden", !demoActive);
    }
    if (demoGuide) {
        demoGuide.classList.toggle("hidden", !demoActive);
    }

    if (currentSession?.user) {
        const bizName = currentSession.business?.businessName || `Business #${currentSession.user.businessId}`;
        setBadge(userBadge, `${currentSession.user.fullName} (${currentSession.user.role})`, "success");
        sidebarLabel.textContent = demoActive ? `${bizName} (DEMO DATA)` : bizName;
        logoutBtn.classList.remove("hidden");
    } else {
        setBadge(userBadge, "Not Signed In", "neutral");
        sidebarLabel.textContent = "Sign in to access tenant data";
        logoutBtn.classList.add("hidden");
    }
}

function switchView(targetView) {
    activeNavView = targetView;

    document.querySelectorAll(".nav-item[data-view]").forEach((btn) => {
        btn.classList.toggle("active", btn.dataset.view === targetView);
    });

    const isProtected = targetView !== "health-view";
    const visibleSection = isProtected && !currentSession ? "auth-view" : targetView;

    ALL_VIEWS.forEach((id) => {
        el(id).classList.toggle("hidden", id !== visibleSection);
    });

    el("pageTitle").textContent = VIEW_TITLES[visibleSection] || "VyapaarFlow";
    el("sidebar").classList.remove("open");

    if (visibleSection === "dashboard-view") {
        loadDashboardView(handlePossibleAuthError);
    } else if (visibleSection === "ai-view") {
        loadAiDashboard();
    } else if (visibleSection === "agents-view") {
        loadAgentsView();
    } else if (visibleSection === "inventory-view") {
        loadInventoryView(handlePossibleAuthError);
    } else if (visibleSection === "sales-view") {
        loadSalesView(handlePossibleAuthError);
    } else if (visibleSection === "purchases-view") {
        loadPurchasesView(handlePossibleAuthError);
    } else if (visibleSection === "parties-view") {
        loadPartiesView(handlePossibleAuthError);
    } else if (visibleSection === "finance-view") {
        loadFinanceView(handlePossibleAuthError);
    } else if (visibleSection === "business-view") {
        loadBusinessView();
    } else if (visibleSection === "health-view") {
        runHealthCheck();
    }
}

async function runHealthCheck() {
    const btn = el("checkHealthBtn");
    const topBadge = el("topbarStatusBadge");
    if (btn) btn.disabled = true;
    setBadge(topBadge, "Checking API...", "neutral");

    try {
        const res = await fetchHealth();
        const data = res.data;
        const isUp = data?.status === "UP";
        setBadge(topBadge, isUp ? "Backend & MySQL Connected" : "DB Attention Needed", isUp ? "success" : "warning");

        el("backendStatusValue").textContent = data?.status || "UNKNOWN";
        el("dbStatusValue").textContent = data?.databaseStatus || "UNKNOWN";
        el("dbNameValue").textContent = data?.databaseName || "-";
        el("dbVersionValue").textContent = data?.databaseVersion || "-";
        el("javaVersionValue").textContent = data?.javaVersion || "-";
        el("lastCheckedValue").textContent = new Date().toLocaleTimeString();
        el("healthMessageBanner").textContent = res.message;
    } catch (error) {
        setBadge(topBadge, "Backend Unreachable", "danger");
        el("backendStatusValue").textContent = "OFFLINE";
        el("healthMessageBanner").textContent = `Could not reach ${getApiBaseUrl()}/api/health (${error.message}).`;
    } finally {
        if (btn) btn.disabled = false;
    }
}

async function loadAiDashboard() {
    try {
        const [statusRes, overviewRes, historyRes] = await Promise.all([
            fetchAiStatus(),
            fetchAiOverview(),
            fetchAiHistory()
        ]);

        const status = statusRes.data;
        const providerBadge = el("aiProviderBadge");
        const isOllama = status.activeProvider === "OLLAMA";
        setBadge(providerBadge, isOllama ? `OLLAMA (${status.configuredModel})` : "DETERMINISTIC FALLBACK", isOllama ? "success" : "warning");
        el("aiProviderMessage").textContent = status.statusMessage;

        const ov = overviewRes.data;
        const cur = ov.currencyCode || "INR";
        el("aiDataModeBadge").textContent = ov.dataMode;
        el("aiDataNoticeText").textContent = ov.dataNotice;
        el("kpiNetSales").textContent = formatMoney(ov.netSales, cur);
        el("kpiMomGrowth").textContent = `${Number(ov.momGrowthPercent) >= 0 ? "+" : ""}${ov.momGrowthPercent}% vs last month`;
        el("kpiNetProfit").textContent = formatMoney(ov.netOperatingProfit, cur);
        el("kpiProfitMargin").textContent = `${ov.profitMarginPercent}% net margin`;
        el("kpiCustomerDue").textContent = formatMoney(ov.customerOutstanding, cur);
        el("kpiSupplierDue").textContent = formatMoney(ov.supplierOutstanding, cur);

        const insightsList = el("overviewInsightsList");
        insightsList.replaceChildren();
        (ov.keyInsights || []).forEach((text) => {
            const li = document.createElement("li");
            li.textContent = text;
            insightsList.appendChild(li);
        });

        const lowBody = el("lowStockTableBody");
        lowBody.replaceChildren();
        if (!(ov.lowStockItems || []).length) {
            const tr = document.createElement("tr");
            const td = document.createElement("td");
            td.colSpan = 3;
            td.textContent = "No low-stock products.";
            tr.appendChild(td);
            lowBody.appendChild(tr);
        } else {
            ov.lowStockItems.forEach((item) => {
                const tr = document.createElement("tr");
                [item.name, `${item.availableQty} ${item.unit}`, `${item.minStockLevel}`].forEach((val) => {
                    const td = document.createElement("td");
                    td.textContent = val;
                    tr.appendChild(td);
                });
                lowBody.appendChild(tr);
            });
        }

        renderAiHistory(historyRes.data || []);
    } catch (error) {
        handlePossibleAuthError(error);
    }
}

function renderAiHistory(items) {
    const tbody = el("aiHistoryTableBody");
    tbody.replaceChildren();
    if (!items.length) {
        const tr = document.createElement("tr");
        const td = document.createElement("td");
        td.colSpan = 5;
        td.textContent = "No AI queries asked yet for this business. Ask a question above to begin.";
        tr.appendChild(td);
        tbody.appendChild(tr);
        return;
    }

    items.forEach((item) => {
        const tr = document.createElement("tr");

        const tdQ = document.createElement("td");
        tdQ.textContent = item.question;
        tr.appendChild(tdQ);

        const tdIntent = document.createElement("td");
        const intentBadge = document.createElement("span");
        intentBadge.className = "badge badge-neutral";
        intentBadge.textContent = item.intent;
        tdIntent.appendChild(intentBadge);
        tr.appendChild(tdIntent);

        const tdProv = document.createElement("td");
        const provBadge = document.createElement("span");
        provBadge.className = `badge ${item.providerUsed === "OLLAMA" ? "badge-success" : "badge-warning"}`;
        provBadge.textContent = item.providerUsed;
        tdProv.appendChild(provBadge);
        tr.appendChild(tdProv);

        const tdMode = document.createElement("td");
        tdMode.textContent = item.dataMode;
        tr.appendChild(tdMode);

        const tdAns = document.createElement("td");
        tdAns.textContent = item.answer.length > 140 ? `${item.answer.slice(0, 140)}...` : item.answer;
        tr.appendChild(tdAns);

        tbody.appendChild(tr);
    });
}

function renderAiChatResult(res) {
    el("aiResponsePanel").classList.remove("hidden");
    el("respIntentBadge").textContent = res.intent;
    setBadge(
        el("respProviderBadge"),
        res.llmEnhanced ? `${res.providerUsed} (${res.modelUsed})` : `${res.providerUsed}`,
        res.llmEnhanced ? "success" : "warning"
    );
    el("respDataModeBadge").textContent = res.dataMode;
    el("respAnswerText").textContent = res.answer;

    const metricsGrid = el("respMetricsGrid");
    metricsGrid.replaceChildren();
    Object.entries(res.verifiedMetrics || {}).forEach(([key, val]) => {
        if (Array.isArray(val)) return;
        const box = document.createElement("div");
        box.className = "kv-item";
        const lbl = document.createElement("div");
        lbl.className = "kv-label";
        lbl.textContent = key;
        const v = document.createElement("div");
        v.className = "kv-value";
        v.textContent = String(val);
        box.appendChild(lbl);
        box.appendChild(v);
        metricsGrid.appendChild(box);
    });

    const actionsList = el("respActionsList");
    actionsList.replaceChildren();
    (res.recommendedActions || []).forEach((act) => {
        const li = document.createElement("li");
        li.textContent = act;
        actionsList.appendChild(li);
    });
}

async function loadAgentsView() {
    try {
        const [agentsRes, tasksRes, remRes] = await Promise.all([
            fetchAgents(),
            fetchAgentTasks(),
            fetchCustomerReminders()
        ]);
        renderAgentCards(agentsRes.data || []);
        renderAgentTasks(tasksRes.data || []);
        renderCustomerReminders(remRes.data);
    } catch (error) {
        handlePossibleAuthError(error);
    }
}

function downloadDataUrl(dataUrl, filename) {
    if (!dataUrl) return;
    const link = document.createElement("a");
    link.href = dataUrl;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
}

function renderCustomerReminders(overview) {
    if (!overview) return;
    if (el("reminderProviderNotice")) {
        el("reminderProviderNotice").textContent = overview.providerNotice || "-";
    }
    const qrWrap = el("reminderQrSummary");
    if (qrWrap) {
        if (overview.qrConfigured && overview.qrDataUrl) {
            qrWrap.classList.remove("hidden");
            el("reminderQrPreviewImg").src = overview.qrDataUrl;
            el("reminderQrLabel").textContent = overview.paymentDisplayName || "Shop Owner Payment QR";
            el("reminderQrMeta").textContent = overview.upiId ? `UPI ID: ${overview.upiId}` : "QR image configured for manual sharing";
            el("downloadReminderQrBtn").onclick = () => downloadDataUrl(overview.qrDataUrl, "shop-payment-qr.png");
        } else {
            qrWrap.classList.add("hidden");
        }
    }

    const tbody = el("remindersTableBody");
    if (!tbody) return;
    tbody.replaceChildren();
    const list = overview.reminders || [];
    if (!list.length) {
        const tr = document.createElement("tr");
        const td = document.createElement("td");
        td.colSpan = 6;
        td.textContent = "No customer reminders generated yet. Run the Customer Due Reminder Agent above.";
        tr.appendChild(td);
        tbody.appendChild(tr);
        return;
    }

    list.forEach((r) => {
        const tr = document.createElement("tr");

        const tdCust = document.createElement("td");
        tdCust.textContent = `${r.customerName}${r.customerPhone ? " (" + r.customerPhone + ")" : ""}`;
        tr.appendChild(tdCust);

        const tdInv = document.createElement("td");
        tdInv.textContent = `${r.invoiceNumber || "-"}${r.dueDate ? " | Due " + r.dueDate : ""}`;
        tr.appendChild(tdInv);

        const tdAmt = document.createElement("td");
        tdAmt.textContent = formatMoney(r.outstandingAmount);
        tr.appendChild(tdAmt);

        const tdMsg = document.createElement("td");
        const msgDiv = document.createElement("div");
        msgDiv.style.fontSize = "12px";
        msgDiv.textContent = r.messageText;
        const qrTag = document.createElement("span");
        qrTag.className = `badge ${r.qrIncluded ? "badge-success" : "badge-warning"}`;
        qrTag.style.marginTop = "4px";
        qrTag.textContent = r.qrIncluded ? "Owner QR Attached" : "No QR Uploaded";
        tdMsg.appendChild(msgDiv);
        tdMsg.appendChild(qrTag);
        tr.appendChild(tdMsg);

        const tdStatus = document.createElement("td");
        const st = document.createElement("span");
        const variant = (r.status === "PENDING_APPROVAL" || r.status === "SENDING") ? "warning"
            : (r.status === "DISMISSED" || r.status === "FAILED") ? "danger" : "success";
        st.className = `badge badge-${variant}`;
        st.textContent = r.status;
        tdStatus.appendChild(st);
        if (r.deliveryChannel && r.deliveryChannel !== "NONE") {
            const chInfo = document.createElement("div");
            chInfo.style.fontSize = "11px";
            chInfo.style.color = "var(--text-muted)";
            chInfo.style.marginTop = "4px";
            chInfo.textContent = `Via ${r.deliveryChannel}${r.providerMessageId ? " (" + r.providerMessageId.slice(0, 18) + ")" : ""}`;
            tdStatus.appendChild(chInfo);
        }
        if (r.lastError) {
            const errDiv = document.createElement("div");
            errDiv.style.fontSize = "11px";
            errDiv.style.color = "var(--status-danger)";
            errDiv.style.marginTop = "2px";
            errDiv.textContent = r.lastError;
            tdStatus.appendChild(errDiv);
        }
        tr.appendChild(tdStatus);

        const tdAct = document.createElement("td");
        const row = document.createElement("div");
        row.className = "btn-row";

        if (r.status === "PENDING_APPROVAL") {
            const appBtn = document.createElement("button");
            appBtn.type = "button";
            appBtn.className = "btn btn-primary btn-sm";
            appBtn.textContent = "Approve";
            appBtn.addEventListener("click", async () => {
                try {
                    const res = await approveCustomerReminder(r.id);
                    showFeedback("agentFeedback", res.message, "success");
                    await loadAgentsView();
                } catch (err) {
                    showFeedback("agentFeedback", err.message, "error");
                }
            });
            const disBtn = document.createElement("button");
            disBtn.type = "button";
            disBtn.className = "btn btn-sm btn-danger";
            disBtn.textContent = "Dismiss";
            disBtn.addEventListener("click", async () => {
                try {
                    const res = await dismissCustomerReminder(r.id);
                    showFeedback("agentFeedback", res.message, "success");
                    await loadAgentsView();
                } catch (err) {
                    showFeedback("agentFeedback", err.message, "error");
                }
            });
            row.appendChild(appBtn);
            row.appendChild(disBtn);
        }

        const copyBtn = document.createElement("button");
        copyBtn.type = "button";
        copyBtn.className = "btn btn-sm";
        copyBtn.textContent = "Copy Text";
        copyBtn.addEventListener("click", async () => {
            try {
                if (navigator.clipboard?.writeText) {
                    await navigator.clipboard.writeText(r.messageText);
                }
                showFeedback("agentFeedback", "Reminder message copied to clipboard.", "success");
            } catch {
                showFeedback("agentFeedback", "Copy failed; copy text manually from the row.", "error");
            }
        });
        row.appendChild(copyBtn);

        if (r.status === "APPROVED" || r.status === "FAILED") {
            const chSel = document.createElement("select");
            chSel.className = "form-input";
            chSel.style.width = "auto";
            chSel.style.padding = "4px 6px";
            chSel.style.fontSize = "12px";
            (overview.channels || []).filter((ch) => ch.channel !== "MANUAL_SHARE").forEach((ch) => {
                const opt = document.createElement("option");
                opt.value = ch.channel;
                opt.textContent = `${ch.channel}${ch.configured ? "" : " (Not Configured)"}`;
                chSel.appendChild(opt);
            });
            const destInput = document.createElement("input");
            destInput.type = "text";
            destInput.className = "form-input";
            destInput.style.width = "140px";
            destInput.style.padding = "4px 6px";
            destInput.style.fontSize = "12px";
            const syncPlaceholder = () => {
                if (chSel.value === "EMAIL") {
                    destInput.value = r.customerEmail || "";
                    destInput.placeholder = "customer@email";
                } else {
                    destInput.value = r.customerPhone || "";
                    destInput.placeholder = "Phone number";
                }
            };
            syncPlaceholder();
            chSel.addEventListener("change", syncPlaceholder);

            const sendBtn = document.createElement("button");
            sendBtn.type = "button";
            sendBtn.className = "btn btn-primary btn-sm";
            sendBtn.textContent = r.status === "FAILED" ? "Retry" : "Send";
            sendBtn.addEventListener("click", async () => {
                sendBtn.disabled = true;
                try {
                    const res = await sendCustomerReminder(r.id, chSel.value, destInput.value);
                    showFeedback("agentFeedback", res.message, res.data?.status === "FAILED" ? "error" : "success");
                    await loadAgentsView();
                } catch (err) {
                    showFeedback("agentFeedback", err.message, "error");
                } finally {
                    sendBtn.disabled = false;
                }
            });

            const shareBtn = document.createElement("button");
            shareBtn.type = "button";
            shareBtn.className = "btn btn-sm";
            shareBtn.textContent = "Mark Shared";
            shareBtn.addEventListener("click", async () => {
                try {
                    const res = await markReminderManuallyShared(r.id);
                    showFeedback("agentFeedback", res.message, "success");
                    await loadAgentsView();
                } catch (err) {
                    showFeedback("agentFeedback", err.message, "error");
                }
            });

            row.appendChild(chSel);
            row.appendChild(destInput);
            row.appendChild(sendBtn);
            row.appendChild(shareBtn);
        }

        tdAct.appendChild(row);
        tr.appendChild(tdAct);
        tbody.appendChild(tr);
    });

    const histBody = el("deliveryHistoryTableBody");
    if (histBody) {
        histBody.replaceChildren();
        const hist = overview.deliveryHistory || [];
        if (!hist.length) {
            const tr = document.createElement("tr");
            const td = document.createElement("td");
            td.colSpan = 4;
            td.textContent = "No notification delivery events recorded yet.";
            tr.appendChild(td);
            histBody.appendChild(tr);
        } else {
            hist.forEach((h) => {
                const tr = document.createElement("tr");
                [
                    h.reminderId ? `#${h.reminderId}` : "-",
                    h.action,
                    h.details || "-",
                    h.createdAt ? new Date(h.createdAt).toLocaleString() : "-"
                ].forEach((val) => {
                    const td = document.createElement("td");
                    td.textContent = String(val);
                    tr.appendChild(td);
                });
                histBody.appendChild(tr);
            });
        }
    }
}

function renderAgentCards(agents) {
    const grid = el("agentCardsGrid");
    grid.replaceChildren();

    agents.forEach((agent) => {
        const card = document.createElement("div");
        card.className = "card";

        const header = document.createElement("div");
        header.className = "card-header";
        const titleWrap = document.createElement("div");
        const title = document.createElement("h3");
        title.className = "card-title";
        title.textContent = agent.displayName;
        const sub = document.createElement("p");
        sub.className = "card-subtitle";
        sub.textContent = agent.description;
        titleWrap.appendChild(title);
        titleWrap.appendChild(sub);

        const statusBadge = document.createElement("span");
        statusBadge.className = `badge ${agent.enabled ? "badge-success" : "badge-warning"}`;
        statusBadge.textContent = agent.enabled ? "Active" : "Paused";
        header.appendChild(titleWrap);
        header.appendChild(statusBadge);
        card.appendChild(header);

        const actions = document.createElement("div");
        actions.className = "btn-row";

        const runBtn = document.createElement("button");
        runBtn.type = "button";
        runBtn.className = "btn btn-primary btn-sm";
        runBtn.textContent = "Run Now";
        runBtn.disabled = !agent.enabled;
        runBtn.addEventListener("click", async () => {
            try {
                const res = await runAgent(agent.agentType);
                showFeedback("agentFeedback", res.message, "success");
                await loadAgentsView();
            } catch (err) {
                showFeedback("agentFeedback", err.message, "error");
            }
        });

        const toggleBtn = document.createElement("button");
        toggleBtn.type = "button";
        toggleBtn.className = "btn btn-sm";
        toggleBtn.textContent = agent.enabled ? "Pause" : "Resume";
        toggleBtn.addEventListener("click", async () => {
            try {
                const res = agent.enabled
                    ? await pauseAgent(agent.agentType)
                    : await resumeAgent(agent.agentType);
                showFeedback("agentFeedback", res.message, "success");
                await loadAgentsView();
            } catch (err) {
                showFeedback("agentFeedback", err.message, "error");
            }
        });

        actions.appendChild(runBtn);
        actions.appendChild(toggleBtn);
        card.appendChild(actions);
        grid.appendChild(card);
    });
}

function renderAgentTasks(tasks) {
    const tbody = el("agentTasksTableBody");
    tbody.replaceChildren();

    const pendingCount = tasks.filter((t) => t.status === "PENDING_APPROVAL").length;
    el("pendingApprovalNavBadge").textContent = String(pendingCount);
    el("pendingApprovalNavBadge").className = `badge ${pendingCount > 0 ? "badge-warning" : "badge-neutral"}`;

    if (!tasks.length) {
        const tr = document.createElement("tr");
        const td = document.createElement("td");
        td.colSpan = 5;
        td.textContent = "No agent runs recorded yet. Click 'Run Now' on an agent above.";
        tr.appendChild(td);
        tbody.appendChild(tr);
        return;
    }

    tasks.forEach((task) => {
        const tr = document.createElement("tr");

        const tdAgent = document.createElement("td");
        tdAgent.textContent = task.agentType;
        tr.appendChild(tdAgent);

        const tdSummary = document.createElement("td");
        const strong = document.createElement("div");
        strong.style.fontWeight = "600";
        strong.textContent = task.title;
        const body = document.createElement("div");
        body.style.fontSize = "12.5px";
        body.style.color = "var(--text-secondary)";
        body.textContent = task.summary;
        tdSummary.appendChild(strong);
        tdSummary.appendChild(body);
        tr.appendChild(tdSummary);

        const tdDedup = document.createElement("td");
        tdDedup.className = "mono";
        tdDedup.textContent = task.dedupKey;
        tr.appendChild(tdDedup);

        const tdStatus = document.createElement("td");
        const stBadge = document.createElement("span");
        const variant = task.status === "PENDING_APPROVAL" ? "warning"
            : (task.status === "FAILED" || task.status === "DISMISSED") ? "danger" : "success";
        stBadge.className = `badge badge-${variant}`;
        stBadge.textContent = task.status;
        tdStatus.appendChild(stBadge);
        tr.appendChild(tdStatus);

        const tdAct = document.createElement("td");
        if (task.status === "PENDING_APPROVAL") {
            const row = document.createElement("div");
            row.className = "btn-row";
            const approveBtn = document.createElement("button");
            approveBtn.type = "button";
            approveBtn.className = "btn btn-primary btn-sm";
            approveBtn.textContent = "Approve";
            approveBtn.addEventListener("click", async () => {
                try {
                    const res = await approveAgentTask(task.id);
                    showFeedback("agentFeedback", res.message, "success");
                    await loadAgentsView();
                } catch (err) {
                    showFeedback("agentFeedback", err.message, "error");
                }
            });

            const dismissBtn = document.createElement("button");
            dismissBtn.type = "button";
            dismissBtn.className = "btn btn-sm btn-danger";
            dismissBtn.textContent = "Dismiss";
            dismissBtn.addEventListener("click", async () => {
                try {
                    const res = await dismissAgentTask(task.id);
                    showFeedback("agentFeedback", res.message, "success");
                    await loadAgentsView();
                } catch (err) {
                    showFeedback("agentFeedback", err.message, "error");
                }
            });

            row.appendChild(approveBtn);
            row.appendChild(dismissBtn);
            tdAct.appendChild(row);
        } else {
            tdAct.textContent = task.recommendedAction || "-";
        }
        tr.appendChild(tdAct);

        tbody.appendChild(tr);
    });
}

async function loadBusinessView() {
    try {
        const [profRes, setRes, qrRes, chanRes] = await Promise.all([
            fetchBusinessProfile(),
            fetchBusinessSettings(),
            fetchPaymentQr(),
            fetchNotificationChannels()
        ]);
        const p = profRes.data;
        el("profBusinessName").value = p.businessName || "";
        el("profBusinessType").value = p.businessType || "";
        el("profPhone").value = p.phone || "";
        el("profEmail").value = p.email || "";
        el("profGst").value = p.gstNumber || "";
        el("profAddress").value = p.address || "";

        const s = setRes.data;
        el("setCurrency").value = s.currencyCode || "INR";
        el("setCreditDays").value = s.defaultCreditDays ?? 15;
        el("setUpiId").value = s.upiId || "";
        el("setPayInstructions").value = s.paymentInstructions || "";
        el("setTaxRate").value = s.defaultTaxRate ?? 0;
        el("setTaxEnabled").checked = Boolean(s.taxEnabled);
        el("setReminderEnabled").checked = Boolean(s.reminderEnabled);
        el("setAllowNegativeStock").checked = Boolean(s.allowNegativeStock);

        renderOwnerPaymentQr(qrRes.data);
        renderNotificationChannels(chanRes.data);
    } catch (error) {
        handlePossibleAuthError(error);
    }
}

function renderNotificationChannels(statusData) {
    const grid = el("notificationChannelsGrid");
    if (!grid || !statusData) return;
    grid.replaceChildren();
    (statusData.channels || []).forEach((ch) => {
        const item = document.createElement("div");
        item.className = "kv-item";
        const lbl = document.createElement("div");
        lbl.className = "kv-label";
        lbl.textContent = ch.displayName;
        const badgeWrap = document.createElement("div");
        badgeWrap.style.margin = "4px 0 6px";
        const badge = document.createElement("span");
        badge.className = `badge ${ch.configured ? "badge-success" : "badge-warning"}`;
        badge.textContent = ch.statusLabel;
        badgeWrap.appendChild(badge);
        const desc = document.createElement("div");
        desc.className = "kpi-meta";
        desc.textContent = ch.details;
        item.appendChild(lbl);
        item.appendChild(badgeWrap);
        item.appendChild(desc);
        grid.appendChild(item);
    });
}

function renderOwnerPaymentQr(qr) {
    if (!qr) return;
    if (el("qrPaymentDisplayName")) el("qrPaymentDisplayName").value = qr.paymentDisplayName || "";
    if (el("qrUpiId")) el("qrUpiId").value = qr.upiId || "";
    if (el("qrInstructions")) el("qrInstructions").value = qr.paymentInstructions || "";

    const badge = el("ownerQrStatusBadge");
    const emptyText = el("ownerQrEmptyText");
    const img = el("ownerQrPreviewImg");
    const meta = el("ownerQrPreviewMeta");
    const removeBtn = el("removeQrBtn");

    if (qr.configured && qr.qrDataUrl) {
        setBadge(badge, "QR Configured", "success");
        emptyText.classList.add("hidden");
        img.src = qr.qrDataUrl;
        img.classList.remove("hidden");
        meta.classList.remove("hidden");
        el("ownerQrPreviewTitle").textContent = qr.paymentDisplayName || "Shop Payment QR";
        el("ownerQrPreviewSub").textContent = qr.upiId ? `UPI: ${qr.upiId}` : (qr.mimeType || "Saved image");
        removeBtn.classList.remove("hidden");
    } else {
        setBadge(badge, "Not Configured", "neutral");
        emptyText.classList.remove("hidden");
        img.removeAttribute("src");
        img.classList.add("hidden");
        meta.classList.add("hidden");
        removeBtn.classList.add("hidden");
    }
}

function handlePossibleAuthError(error) {
    if (error?.status === 401) {
        clearAuthSession();
        currentSession = null;
        updateSessionChrome();
        switchView("dashboard-view");
    }
}

async function restoreSession() {
    const token = getAuthToken();
    const saved = getSavedSession();
    if (!token || !saved) {
        currentSession = null;
        updateSessionChrome();
        return;
    }
    try {
        const me = await fetchCurrentUser();
        currentSession = { ...saved, user: me.data };
        updateSessionChrome();
    } catch {
        clearAuthSession();
        currentSession = null;
        updateSessionChrome();
    }
}

function bindEvents() {
    document.querySelectorAll(".nav-item[data-view]").forEach((btn) => {
        btn.addEventListener("click", () => switchView(btn.dataset.view));
    });
    document.querySelectorAll(".demo-nav-btn[data-view]").forEach((btn) => {
        btn.addEventListener("click", () => switchView(btn.dataset.view));
    });

    el("mobileMenuBtn").addEventListener("click", () => {
        el("sidebar").classList.toggle("open");
    });

    function showAuthSubForm(mode) {
        const isLogin = mode === "login";
        const isReg = mode === "register";
        const isForgot = mode === "forgot";
        const isReset = mode === "reset";
        el("showLoginTabBtn").classList.toggle("active", isLogin || isForgot || isReset);
        el("showRegisterTabBtn").classList.toggle("active", isReg);
        el("loginForm").classList.toggle("hidden", !isLogin);
        el("registerForm").classList.toggle("hidden", !isReg);
        el("forgotPasswordForm").classList.toggle("hidden", !isForgot);
        el("resetPasswordForm").classList.toggle("hidden", !isReset);
        hideFeedback("authFeedback");
    }

    el("showLoginTabBtn").addEventListener("click", () => showAuthSubForm("login"));
    el("showRegisterTabBtn").addEventListener("click", () => showAuthSubForm("register"));
    el("showForgotPasswordBtn").addEventListener("click", () => {
        el("forgotEmail").value = el("loginEmail").value || "";
        showAuthSubForm("forgot");
    });
    el("backToLoginFromForgot").addEventListener("click", () => showAuthSubForm("login"));
    el("backToLoginFromReset").addEventListener("click", () => showAuthSubForm("login"));
    el("openResetFormLink").addEventListener("click", () => showAuthSubForm("reset"));

    el("forgotPasswordForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        hideFeedback("authFeedback");
        el("forgotSubmitBtn").disabled = true;
        try {
            const res = await requestForgotPassword(el("forgotEmail").value);
            const info = res.data;
            const type = info?.emailDeliveryConfigured ? "success" : "success";
            showFeedback("authFeedback", res.message, type);
        } catch (err) {
            showFeedback("authFeedback", err.message, "error");
        } finally {
            el("forgotSubmitBtn").disabled = false;
        }
    });

    el("resetPasswordForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        hideFeedback("authFeedback");
        const np = el("resetNewPassword").value;
        const cp = el("resetConfirmPassword").value;
        if (np !== cp) {
            showFeedback("authFeedback", "New password and confirmation do not match.", "error");
            return;
        }
        el("resetSubmitBtn").disabled = true;
        try {
            const res = await resetPasswordWithToken({
                token: el("resetTokenInput").value,
                newPassword: np,
                confirmPassword: cp
            });
            el("resetPasswordForm").reset();
            showAuthSubForm("login");
            showFeedback("authFeedback", res.message, "success");
        } catch (err) {
            showFeedback("authFeedback", err.message, "error");
        } finally {
            el("resetSubmitBtn").disabled = false;
        }
    });

    el("loginForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        hideFeedback("authFeedback");
        el("loginSubmitBtn").disabled = true;
        try {
            const res = await loginUser({
                email: el("loginEmail").value,
                password: el("loginPassword").value
            });
            saveAuthSession(res.data);
            currentSession = { user: res.data.user, business: res.data.business };
            updateSessionChrome();
            switchView("dashboard-view");
        } catch (err) {
            showFeedback("authFeedback", err.message, "error");
        } finally {
            el("loginSubmitBtn").disabled = false;
        }
    });

    el("registerForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        hideFeedback("authFeedback");
        el("registerSubmitBtn").disabled = true;
        try {
            const res = await registerBusiness({
                businessName: el("regBusinessName").value,
                businessType: el("regBusinessType").value,
                ownerName: el("regOwnerName").value,
                phone: el("regPhone").value,
                email: el("regEmail").value,
                password: el("regPassword").value,
                address: el("regAddress").value
            });
            saveAuthSession(res.data);
            currentSession = { user: res.data.user, business: res.data.business };
            updateSessionChrome();
            switchView("dashboard-view");
        } catch (err) {
            showFeedback("authFeedback", err.message, "error");
        } finally {
            el("registerSubmitBtn").disabled = false;
        }
    });

    el("logoutBtn").addEventListener("click", async () => {
        try {
            await logoutUser();
        } catch {
            // Clear local JWT regardless
        }
        clearAuthSession();
        currentSession = null;
        updateSessionChrome();
        switchView("dashboard-view");
    });

    el("aiChatForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        const question = el("aiQuestionInput").value.trim();
        if (!question) return;
        el("aiAskBtn").disabled = true;
        el("aiAskBtn").textContent = "Analyzing...";
        try {
            const res = await askAiAssistant(question);
            renderAiChatResult(res.data);
            const historyRes = await fetchAiHistory();
            renderAiHistory(historyRes.data || []);
        } catch (err) {
            handlePossibleAuthError(err);
        } finally {
            el("aiAskBtn").disabled = false;
            el("aiAskBtn").textContent = "Analyze";
        }
    });

    document.querySelectorAll(".chip-btn[data-prompt]").forEach((chip) => {
        chip.addEventListener("click", () => {
            el("aiQuestionInput").value = chip.dataset.prompt;
            el("aiChatForm").requestSubmit();
        });
    });

    el("refreshOverviewBtn").addEventListener("click", loadAiDashboard);
    el("refreshAgentsBtn").addEventListener("click", loadAgentsView);
    if (el("refreshRemindersBtn")) {
        el("refreshRemindersBtn").addEventListener("click", loadAgentsView);
    }

    if (el("paymentQrMetaForm")) {
        el("paymentQrMetaForm").addEventListener("submit", async (e) => {
            e.preventDefault();
            hideFeedback("qrFeedback");
            try {
                const res = await updatePaymentQrMeta({
                    paymentDisplayName: el("qrPaymentDisplayName").value,
                    upiId: el("qrUpiId").value,
                    paymentInstructions: el("qrInstructions").value
                });
                renderOwnerPaymentQr(res.data);
                showFeedback("qrFeedback", res.message, "success");
            } catch (err) {
                showFeedback("qrFeedback", err.message, "error");
            }
        });
    }

    if (el("paymentQrUploadForm")) {
        el("paymentQrUploadForm").addEventListener("submit", async (e) => {
            e.preventDefault();
            hideFeedback("qrFeedback");
            const file = el("ownerQrFileInput").files?.[0];
            if (!file) {
                showFeedback("qrFeedback", "Please choose a PNG, JPG, or WEBP QR image file.", "error");
                return;
            }
            el("uploadQrBtn").disabled = true;
            try {
                const res = await uploadPaymentQrFile(file);
                el("ownerQrFileInput").value = "";
                renderOwnerPaymentQr(res.data);
                showFeedback("qrFeedback", res.message, "success");
            } catch (err) {
                showFeedback("qrFeedback", err.message, "error");
            } finally {
                el("uploadQrBtn").disabled = false;
            }
        });
    }

    if (el("removeQrBtn")) {
        el("removeQrBtn").addEventListener("click", async () => {
            hideFeedback("qrFeedback");
            try {
                const res = await removePaymentQr();
                renderOwnerPaymentQr(res.data);
                showFeedback("qrFeedback", res.message, "success");
            } catch (err) {
                showFeedback("qrFeedback", err.message, "error");
            }
        });
    }

    el("businessProfileForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        hideFeedback("profileFeedback");
        try {
            const res = await updateBusinessProfile({
                businessName: el("profBusinessName").value,
                businessType: el("profBusinessType").value,
                phone: el("profPhone").value,
                email: el("profEmail").value,
                gstNumber: el("profGst").value,
                address: el("profAddress").value
            });
            currentSession = { ...currentSession, business: res.data };
            updateSessionChrome();
            showFeedback("profileFeedback", res.message, "success");
        } catch (err) {
            showFeedback("profileFeedback", err.message, "error");
        }
    });

    el("businessSettingsForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        hideFeedback("settingsFeedback");
        try {
            const res = await updateBusinessSettings({
                currencyCode: el("setCurrency").value,
                defaultCreditDays: Number(el("setCreditDays").value),
                upiId: el("setUpiId").value,
                paymentInstructions: el("setPayInstructions").value,
                taxEnabled: el("setTaxEnabled").checked,
                defaultTaxRate: Number(el("setTaxRate").value),
                reminderEnabled: el("setReminderEnabled").checked,
                allowNegativeStock: el("setAllowNegativeStock").checked
            });
            showFeedback("settingsFeedback", res.message, "success");
        } catch (err) {
            showFeedback("settingsFeedback", err.message, "error");
        }
    });

    el("apiBaseInput").value = getApiBaseUrl();
    el("checkHealthBtn").addEventListener("click", runHealthCheck);
    el("saveApiBaseBtn").addEventListener("click", () => {
        el("apiBaseInput").value = setApiBaseUrl(el("apiBaseInput").value);
        runHealthCheck();
    });

    bindErpEvents(handlePossibleAuthError);
}

async function init() {
    bindEvents();
    await runHealthCheck();
    await restoreSession();
    const params = new URLSearchParams(window.location.search);
    const resetToken = params.get("resetToken");
    if (resetToken && !currentSession) {
        switchView("auth-view");
        el("loginForm").classList.add("hidden");
        el("registerForm").classList.add("hidden");
        el("forgotPasswordForm").classList.add("hidden");
        el("resetPasswordForm").classList.remove("hidden");
        el("resetTokenInput").value = resetToken;
        return;
    }
    switchView(activeNavView);
}

document.addEventListener("DOMContentLoaded", init);
