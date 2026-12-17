import {
    adjustInventoryStock,
    createCategory,
    createCustomer,
    createExpense,
    createProduct,
    createPurchase,
    createSale,
    createSupplier,
    fetchAnalyticsGraphs,
    fetchBusinessSettings,
    fetchCategories,
    fetchCustomerLedger,
    fetchCustomers,
    fetchDashboardAnalytics,
    fetchExpenses,
    fetchInventoryMovements,
    fetchPayments,
    fetchProductById,
    fetchProducts,
    fetchPurchases,
    fetchSaleInvoice,
    fetchSales,
    fetchSupplierLedger,
    fetchSuppliers,
    recordPayment,
    requestAiChartAnalysis
} from "./api.js";

const el = (id) => document.getElementById(id);

let cachedProducts = [];
let cachedCustomers = [];
let cachedSuppliers = [];
let cachedBusinessSettings = { currencyCode: "INR", taxEnabled: false, defaultTaxRate: 0 };

function roundCurrency(value) {
    return Math.round((value + Number.EPSILON) * 100) / 100;
}

function parsePositiveNumber(raw) {
    if (raw === null || raw === undefined) return null;
    const text = String(raw).trim();
    if (!text) return null;
    const num = Number(text);
    return Number.isFinite(num) && num > 0 ? num : null;
}

function parseNonNegativeNumber(raw) {
    if (raw === null || raw === undefined) return null;
    const text = String(raw).trim();
    if (!text) return null;
    const num = Number(text);
    return Number.isFinite(num) && num >= 0 ? num : null;
}

function showFeedback(nodeId, message, type) {
    const node = el(nodeId);
    if (!node) return;
    node.textContent = message;
    node.className = `feedback-banner ${type}`;
}

export function formatMoney(amount, currency = "INR") {
    if (amount === null || amount === undefined || amount === "") return "-";
    const num = Number(amount);
    if (Number.isNaN(num)) return String(amount);
    const symbol = currency === "INR" ? "₹" : `${currency} `;
    return `${symbol}${num.toLocaleString("en-IN", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

function fillSelect(selectEl, items, labelFn, placeholder) {
    if (!selectEl) return;
    const prev = selectEl.value;
    selectEl.replaceChildren();
    if (placeholder !== null) {
        const opt = document.createElement("option");
        opt.value = "";
        opt.textContent = placeholder;
        selectEl.appendChild(opt);
    }
    items.forEach((item) => {
        const opt = document.createElement("option");
        opt.value = String(item.id);
        opt.textContent = labelFn(item);
        selectEl.appendChild(opt);
    });
    if (prev && [...selectEl.options].some((o) => o.value === prev)) {
        selectEl.value = prev;
    }
}

export async function loadDashboardView(onAuthErr) {
    try {
        const res = await fetchDashboardAnalytics();
        const d = res.data;
        const c = d.currencyCode || "INR";

        el("dashTodaySales").textContent = formatMoney(d.todaySales, c);
        el("dashBusinessName").textContent = `${d.businessName} (${d.dataMode})`;
        el("dashNetSales").textContent = formatMoney(d.monthlyNetSales, c);
        el("dashSalesBreakdown").textContent = `UPI ${formatMoney(d.upiCollected, c)} | Cash ${formatMoney(d.cashCollected, c)}`;
        el("dashNetProfit").textContent = formatMoney(d.netOperatingProfit, c);
        el("dashProfitMeta").textContent = `Gross ${formatMoney(d.grossProfit, c)} (${d.profitMarginPercent}% margin)`;
        el("dashInventoryVal").textContent = formatMoney(d.inventoryValuation, c);
        el("dashInventoryMeta").textContent = `${d.totalProducts} active SKUs (${d.lowStockCount} low stock)`;
        el("dashPurchases").textContent = formatMoney(d.monthlyPurchases, c);
        el("dashExpenses").textContent = formatMoney(d.operatingExpenses, c);
        el("dashCustomerDue").textContent = formatMoney(d.customerOutstanding, c);
        el("dashSupplierDue").textContent = formatMoney(d.supplierOutstanding, c);

        const topBody = el("dashTopProductsBody");
        topBody.replaceChildren();
        if (!(d.topProducts || []).length) {
            const tr = document.createElement("tr");
            const td = document.createElement("td");
            td.colSpan = 4;
            td.textContent = "No sales recorded this month yet.";
            tr.appendChild(td);
            topBody.appendChild(tr);
        } else {
            d.topProducts.forEach((p) => {
                const tr = document.createElement("tr");
                [p.name, p.unitsSold, formatMoney(p.revenue, c), formatMoney(p.profit, c)].forEach((v) => {
                    const td = document.createElement("td");
                    td.textContent = String(v);
                    tr.appendChild(td);
                });
                topBody.appendChild(tr);
            });
        }

        const lowBody = el("dashLowStockBody");
        lowBody.replaceChildren();
        if (!(d.lowStockItems || []).length) {
            const tr = document.createElement("tr");
            const td = document.createElement("td");
            td.colSpan = 4;
            td.textContent = "No low-stock alerts.";
            tr.appendChild(td);
            lowBody.appendChild(tr);
        } else {
            d.lowStockItems.forEach((item) => {
                const tr = document.createElement("tr");
                [item.sku, item.name, `${item.availableQty} ${item.unit}`, item.minStockLevel].forEach((v) => {
                    const td = document.createElement("td");
                    td.textContent = String(v);
                    tr.appendChild(td);
                });
                lowBody.appendChild(tr);
            });
        }

        const expBody = el("dashExpenseBody");
        expBody.replaceChildren();
        if (!(d.expenseBreakdown || []).length) {
            const tr = document.createElement("tr");
            const td = document.createElement("td");
            td.colSpan = 2;
            td.textContent = "No expenses recorded this month.";
            tr.appendChild(td);
            expBody.appendChild(tr);
        } else {
            d.expenseBreakdown.forEach((e) => {
                const tr = document.createElement("tr");
                [e.category, formatMoney(e.amount, c)].forEach((v) => {
                    const td = document.createElement("td");
                    td.textContent = String(v);
                    tr.appendChild(td);
                });
                expBody.appendChild(tr);
            });
        }

        await loadBusinessAnalysisGraphs(onAuthErr);
    } catch (err) {
        onAuthErr(err);
    }
}

const CHART_COLORS = ["#0f766e", "#2563eb", "#d97706", "#059669", "#64748b"];
const SVG_NS = "http://www.w3.org/2000/svg";

function svgEl(tag, attrs = {}, text = null) {
    const node = document.createElementNS(SVG_NS, tag);
    Object.entries(attrs).forEach(([k, v]) => node.setAttribute(k, String(v)));
    if (text !== null) node.textContent = text;
    return node;
}

function formatChartVal(val, chart) {
    return chart.valueKind === "CURRENCY" ? formatMoney(val, chart.currencyCode || "INR") : String(Number(val));
}

function shortAxisLabel(text, maxLen = 12) {
    const s = String(text || "");
    return s.length > maxLen ? `${s.slice(0, maxLen - 1)}…` : s;
}

function renderChartCard(container, chart) {
    container.replaceChildren();

    const header = document.createElement("div");
    header.className = "card-header";
    const titleWrap = document.createElement("div");
    const h3 = document.createElement("h3");
    h3.className = "card-title";
    h3.textContent = chart.title;
    const sub = document.createElement("p");
    sub.className = "card-subtitle";
    sub.textContent = chart.subtitle || "";
    titleWrap.appendChild(h3);
    titleWrap.appendChild(sub);
    header.appendChild(titleWrap);
    container.appendChild(header);

    if (!(chart.labels || []).length || !(chart.series || []).length) {
        const empty = document.createElement("div");
        empty.className = "chart-empty";
        empty.textContent = chart.emptyMessage || "No records available for this graph yet.";
        container.appendChild(empty);
        return;
    }

    const legend = document.createElement("div");
    legend.className = "chart-legend";
    chart.series.forEach((s, idx) => {
        const item = document.createElement("span");
        item.className = "legend-item";
        const sw = document.createElement("span");
        sw.className = "legend-swatch";
        sw.style.background = CHART_COLORS[idx % CHART_COLORS.length];
        item.appendChild(sw);
        item.appendChild(document.createTextNode(s.name));
        legend.appendChild(item);
    });
    container.appendChild(legend);

    const wrap = document.createElement("div");
    wrap.className = "svg-chart-wrap";
    wrap.appendChild(buildChartSvg(chart));
    container.appendChild(wrap);
}

function buildChartSvg(chart) {
    const W = 560;
    const H = 230;
    const svg = svgEl("svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": chart.title });

    const allVals = chart.series.flatMap((s) => s.values.map((v) => Number(v || 0)));
    const maxVal = Math.max(1, ...allVals, 0);
    const minVal = Math.min(0, ...allVals);

    if (chart.chartType === "HORIZONTAL_BAR") {
        const left = 128;
        const right = 88;
        const top = 10;
        const rowH = Math.min(28, Math.floor((H - 20) / Math.max(1, chart.labels.length)));
        const plotW = W - left - right;
        chart.labels.forEach((label, i) => {
            const yBase = top + i * rowH;
            svg.appendChild(svgEl("text", {
                x: left - 8, y: yBase + rowH * 0.55, "text-anchor": "end",
                "font-size": "11", fill: "#475569"
            }, shortAxisLabel(label, 18)));
            const subH = Math.max(6, Math.floor((rowH - 6) / chart.series.length));
            chart.series.forEach((s, sIdx) => {
                const v = Math.max(0, Number(s.values[i] || 0));
                const barW = Math.max(2, (v / maxVal) * plotW);
                const y = yBase + 3 + sIdx * subH;
                svg.appendChild(svgEl("rect", {
                    x: left, y, width: barW, height: Math.max(4, subH - 2), rx: 2,
                    fill: CHART_COLORS[sIdx % CHART_COLORS.length]
                }));
                if (sIdx === 0) {
                    svg.appendChild(svgEl("text", {
                        x: left + barW + 6, y: y + Math.max(8, subH * 0.8),
                        "font-size": "10.5", fill: "#334155"
                    }, formatChartVal(v, chart)));
                }
            });
        });
        return svg;
    }

    if (chart.chartType === "DOUGHNUT" && chart.series.length === 1) {
        const vals = chart.series[0].values.map((v) => Math.max(0, Number(v || 0)));
        const total = vals.reduce((a, b) => a + b, 0) || 1;
        const cx = 135;
        const cy = 115;
        const r = 78;
        const ir = 42;
        let angle = -Math.PI / 2;
        vals.forEach((v, idx) => {
            const slice = (v / total) * Math.PI * 2;
            const end = angle + slice;
            const large = slice > Math.PI ? 1 : 0;
            const x1 = cx + r * Math.cos(angle);
            const y1 = cy + r * Math.sin(angle);
            const x2 = cx + r * Math.cos(end);
            const y2 = cy + r * Math.sin(end);
            const ix1 = cx + ir * Math.cos(end);
            const iy1 = cy + ir * Math.sin(end);
            const ix2 = cx + ir * Math.cos(angle);
            const iy2 = cy + ir * Math.sin(angle);
            if (v > 0) {
                const d = `M ${x1} ${y1} A ${r} ${r} 0 ${large} 1 ${x2} ${y2} L ${ix1} ${iy1} A ${ir} ${ir} 0 ${large} 0 ${ix2} ${iy2} Z`;
                svg.appendChild(svgEl("path", { d, fill: CHART_COLORS[idx % CHART_COLORS.length] }));
            }
            svg.appendChild(svgEl("rect", {
                x: 250, y: 32 + idx * 24, width: 10, height: 10, rx: 2,
                fill: CHART_COLORS[idx % CHART_COLORS.length]
            }));
            svg.appendChild(svgEl("text", {
                x: 268, y: 41 + idx * 24, "font-size": "11", fill: "#334155"
            }, `${shortAxisLabel(chart.labels[idx], 16)}: ${formatChartVal(v, chart)}`));
            angle = end;
        });
        return svg;
    }

    const left = 64;
    const right = 18;
    const top = 16;
    const bottom = 36;
    const plotW = W - left - right;
    const plotH = H - top - bottom;
    const span = Math.max(1, maxVal - minVal);
    const yFor = (val) => top + ((maxVal - val) / span) * plotH;
    const zeroY = yFor(0);

    // Horizontal gridlines
    for (let g = 0; g <= 3; g++) {
        const val = minVal + (span * g) / 3;
        const y = yFor(val);
        svg.appendChild(svgEl("line", { x1: left, y1: y, x2: W - right, y2: y, stroke: "#e2e8f0", "stroke-width": 1 }));
        svg.appendChild(svgEl("text", {
            x: left - 6, y: y + 3, "text-anchor": "end", "font-size": "10", fill: "#64748b"
        }, chart.valueKind === "CURRENCY" ? Math.round(val).toLocaleString("en-IN") : String(Math.round(val))));
    }

    const n = chart.labels.length;
    if (chart.chartType === "LINE") {
        const stepX = n > 1 ? plotW / (n - 1) : plotW / 2;
        chart.series.forEach((s, sIdx) => {
            const pts = s.values.map((v, i) => `${left + (n > 1 ? i * stepX : stepX)},${yFor(Number(v || 0))}`).join(" ");
            svg.appendChild(svgEl("polyline", {
                fill: "none", stroke: CHART_COLORS[sIdx % CHART_COLORS.length], "stroke-width": 2.4, points: pts
            }));
            s.values.forEach((v, i) => {
                const cx = left + (n > 1 ? i * stepX : stepX);
                const cy = yFor(Number(v || 0));
                svg.appendChild(svgEl("circle", { cx, cy, r: 3.5, fill: CHART_COLORS[sIdx % CHART_COLORS.length] }));
            });
        });
        const labelStep = Math.max(1, Math.ceil(n / 6));
        chart.labels.forEach((lbl, i) => {
            if (i % labelStep === 0 || i === n - 1) {
                const x = left + (n > 1 ? i * stepX : stepX);
                svg.appendChild(svgEl("text", {
                    x, y: H - 10, "text-anchor": "middle", "font-size": "10", fill: "#64748b"
                }, shortAxisLabel(lbl, 10)));
            }
        });
        return svg;
    }

    // BAR chart (single or grouped)
    const groupW = plotW / Math.max(1, n);
    const seriesCount = chart.series.length;
    const barW = Math.max(6, Math.min(28, (groupW * 0.72) / Math.max(1, seriesCount)));
    chart.labels.forEach((lbl, i) => {
        const groupStart = left + i * groupW + (groupW - barW * seriesCount) / 2;
        chart.series.forEach((s, sIdx) => {
            const val = Number(s.values[i] || 0);
            const yVal = yFor(val);
            const rectY = Math.min(zeroY, yVal);
            const rectH = Math.max(2, Math.abs(zeroY - yVal));
            svg.appendChild(svgEl("rect", {
                x: groupStart + sIdx * barW, y: rectY, width: Math.max(4, barW - 2), height: rectH, rx: 2,
                fill: CHART_COLORS[sIdx % CHART_COLORS.length]
            }));
        });
        svg.appendChild(svgEl("text", {
            x: left + i * groupW + groupW / 2, y: H - 10, "text-anchor": "middle", "font-size": "10", fill: "#64748b"
        }, shortAxisLabel(lbl, 11)));
    });
    return svg;
}

async function loadBusinessAnalysisGraphs(onAuthErr) {
    const range = el("analyticsRangeSelect")?.value || "30d";
    try {
        const [graphsRes, aiChartRes] = await Promise.all([
            fetchAnalyticsGraphs(range),
            requestAiChartAnalysis("Show sales trend and overall business performance", range)
        ]);
        const grid = el("businessChartsGrid");
        if (grid) {
            grid.replaceChildren();
            (graphsRes.data?.charts || []).forEach((chart) => {
                const card = document.createElement("div");
                card.className = "chart-card";
                renderChartCard(card, chart);
                grid.appendChild(card);
            });
        }
        if (aiChartRes?.data) {
            renderAiChartResponse(aiChartRes.data);
        }
    } catch (err) {
        onAuthErr(err);
    }
}

function renderAiChartResponse(res) {
    const host = el("aiFeaturedChartHost");
    if (host && res.chart) {
        renderChartCard(host, res.chart);
    }
    if (el("aiChartKeyBadge")) el("aiChartKeyBadge").textContent = `${res.selectedChartKey} (${res.selectedChartType})`;
    if (el("aiChartProviderBadge")) {
        el("aiChartProviderBadge").textContent = res.llmEnhanced ? `${res.providerUsed} (${res.modelUsed})` : res.providerUsed;
        el("aiChartProviderBadge").className = `badge ${res.llmEnhanced ? "badge-success" : "badge-warning"}`;
    }
    if (el("aiChartExplanationText")) el("aiChartExplanationText").textContent = res.explanation || "-";
    if (el("aiChartValidationNote")) el("aiChartValidationNote").textContent = res.validationNote || "-";
    const list = el("aiChartInsightsList");
    if (list) {
        list.replaceChildren();
        (res.keyInsights || []).forEach((txt) => {
            const li = document.createElement("li");
            li.textContent = txt;
            list.appendChild(li);
        });
    }
}

export async function loadInventoryView(onAuthErr) {
    try {
        const search = el("prodSearchInput").value.trim();
        const lowStockOnly = el("prodLowStockFilter").checked;
        const [catRes, prodRes, mvRes] = await Promise.all([
            fetchCategories(),
            fetchProducts({ search, lowStockOnly }),
            fetchInventoryMovements()
        ]);

        const categories = catRes.data || [];
        cachedProducts = prodRes.data || [];

        fillSelect(el("prodCategory"), categories, (c) => c.name, "Uncategorized");
        fillSelect(el("adjProduct"), cachedProducts, (p) => `${p.name} (${p.sku}) — ${p.currentStock} ${p.unit}`, null);

        const pBody = el("productsTableBody");
        pBody.replaceChildren();
        if (!cachedProducts.length) {
            const tr = document.createElement("tr");
            const td = document.createElement("td");
            td.colSpan = 8;
            td.textContent = "No products found. Add a product above.";
            tr.appendChild(td);
            pBody.appendChild(tr);
        } else {
            cachedProducts.forEach((p) => {
                const tr = document.createElement("tr");
                [
                    p.sku,
                    p.name,
                    p.categoryName || "-",
                    formatMoney(p.purchasePrice),
                    formatMoney(p.sellingPrice),
                    `${p.currentStock} ${p.unit}`,
                    `${p.minStockLevel}`
                ].forEach((v) => {
                    const td = document.createElement("td");
                    td.textContent = String(v);
                    tr.appendChild(td);
                });
                const tdSt = document.createElement("td");
                const b = document.createElement("span");
                b.className = `badge ${p.lowStock ? "badge-warning" : "badge-success"}`;
                b.textContent = p.lowStock ? "Low Stock" : "In Stock";
                tdSt.appendChild(b);
                tr.appendChild(tdSt);
                pBody.appendChild(tr);
            });
        }

        const mBody = el("movementsTableBody");
        mBody.replaceChildren();
        (mvRes.data || []).slice(0, 20).forEach((m) => {
            const tr = document.createElement("tr");
            [m.productName, m.movementType, m.quantityChange, m.balanceAfter, m.notes || "-"].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            mBody.appendChild(tr);
        });
    } catch (err) {
        onAuthErr(err);
    }
}

function addLineRow(containerId, priceField, previewFn) {
    const container = el(containerId);
    const row = document.createElement("div");
    row.className = "line-item-row";

    const sel = document.createElement("select");
    sel.className = "form-input line-product";
    sel.required = true;
    fillSelect(sel, cachedProducts.filter((p) => p.active),
        (p) => `${p.name} (${p.sku}) — Stock: ${p.currentStock} ${p.unit}`, "Select product...");

    const qty = document.createElement("input");
    qty.type = "number";
    qty.step = "0.001";
    qty.min = "0.001";
    qty.value = "1";
    qty.required = true;
    qty.className = "form-input line-qty";
    qty.placeholder = "Qty";

    const price = document.createElement("input");
    price.type = "number";
    price.step = "0.01";
    price.min = "0";
    price.required = true;
    price.className = "form-input line-price";
    price.placeholder = "Rate";

    sel.addEventListener("change", () => {
        const prod = cachedProducts.find((p) => String(p.id) === sel.value);
        if (prod) {
            price.value = String(prod[priceField]);
        }
        previewFn();
    });
    qty.addEventListener("input", previewFn);
    price.addEventListener("input", previewFn);

    const rmBtn = document.createElement("button");
    rmBtn.type = "button";
    rmBtn.className = "btn btn-sm btn-danger";
    rmBtn.textContent = "Remove";
    rmBtn.addEventListener("click", () => {
        if (container.children.length > 1) {
            row.remove();
            previewFn();
        }
    });

    row.appendChild(sel);
    row.appendChild(qty);
    row.appendChild(price);
    row.appendChild(rmBtn);
    container.appendChild(row);
}

function applyProductSellingPriceToRow(row, prod) {
    const priceInput = row.querySelector(".line-price");
    if (!priceInput) return;
    if (!prod || prod.sellingPrice === null || prod.sellingPrice === undefined) {
        priceInput.value = "";
        priceInput.dataset.unitPrice = "";
        return;
    }
    const sellingPrice = Number(prod.sellingPrice);
    if (!Number.isFinite(sellingPrice) || sellingPrice < 0) {
        priceInput.value = "";
        priceInput.dataset.unitPrice = "";
        return;
    }
    const formatted = sellingPrice.toFixed(2);
    priceInput.value = formatted;
    priceInput.dataset.unitPrice = formatted;
}

function addSaleLineRow() {
    const container = el("saleLinesContainer");
    const row = document.createElement("div");
    row.className = "sale-line-row";
    row._lookupSeq = 0;

    const sel = document.createElement("select");
    sel.className = "form-input line-product";
    sel.required = true;
    fillSelect(sel, cachedProducts.filter((p) => p.active),
        (p) => `${p.name} (${p.sku}) — Stock: ${p.currentStock} ${p.unit}`, "Select product...");

    const qty = document.createElement("input");
    qty.type = "number";
    qty.step = "0.001";
    qty.min = "0.001";
    qty.value = "1";
    qty.required = true;
    qty.className = "form-input line-qty";
    qty.placeholder = "Qty";

    const price = document.createElement("input");
    price.type = "number";
    price.step = "0.01";
    price.min = "0";
    price.readOnly = true;
    price.tabIndex = -1;
    price.className = "form-input line-price line-price-readonly";
    price.placeholder = "Auto price";
    price.setAttribute("aria-label", "Selling price per unit");

    const lineTotalEl = document.createElement("div");
    lineTotalEl.className = "line-total-cell";
    lineTotalEl.textContent = formatMoney(0, cachedBusinessSettings.currencyCode || "INR");

    sel.addEventListener("change", async () => {
        const seq = ++row._lookupSeq;
        if (!sel.value) {
            applyProductSellingPriceToRow(row, null);
            updateSalePreview();
            return;
        }
        const cached = cachedProducts.find((p) => String(p.id) === sel.value);
        applyProductSellingPriceToRow(row, cached || null);
        updateSalePreview();

        try {
            const res = await fetchProductById(sel.value);
            if (row._lookupSeq !== seq) return;
            const fresh = res?.data;
            if (fresh) {
                const idx = cachedProducts.findIndex((p) => String(p.id) === String(fresh.id));
                if (idx >= 0) {
                    cachedProducts[idx] = fresh;
                } else {
                    cachedProducts.push(fresh);
                }
                applyProductSellingPriceToRow(row, fresh);
                updateSalePreview();
            }
        } catch (err) {
            if (row._lookupSeq === seq && !cached) {
                showFeedback("salesFeedback", err.message, "error");
            }
        }
    });
    qty.addEventListener("input", updateSalePreview);

    const rmBtn = document.createElement("button");
    rmBtn.type = "button";
    rmBtn.className = "btn btn-sm btn-danger";
    rmBtn.textContent = "Remove";
    rmBtn.addEventListener("click", () => {
        if (container.children.length > 1) {
            row.remove();
            updateSalePreview();
        }
    });

    row.appendChild(sel);
    row.appendChild(qty);
    row.appendChild(price);
    row.appendChild(lineTotalEl);
    row.appendChild(rmBtn);
    container.appendChild(row);
}

function updateSalePreview() {
    const currency = cachedBusinessSettings.currencyCode || "INR";
    let subCents = 0;

    document.querySelectorAll("#saleLinesContainer .sale-line-row").forEach((row) => {
        const prodId = row.querySelector(".line-product").value;
        const qtyVal = parsePositiveNumber(row.querySelector(".line-qty").value);
        const priceEl = row.querySelector(".line-price");
        const priceVal = parseNonNegativeNumber(priceEl.dataset.unitPrice || priceEl.value);
        const lineTotalEl = row.querySelector(".line-total-cell");

        if (prodId && qtyVal !== null && priceVal !== null) {
            const lineTotal = roundCurrency(qtyVal * priceVal);
            subCents += Math.round(lineTotal * 100);
            lineTotalEl.textContent = formatMoney(lineTotal, currency);
        } else {
            lineTotalEl.textContent = formatMoney(0, currency);
        }
    });

    const sub = subCents / 100;
    const discRaw = el("saleDiscount").value.trim();
    const parsedDisc = discRaw === "" ? 0 : parseNonNegativeNumber(discRaw);
    const disc = parsedDisc === null ? 0 : Math.min(roundCurrency(parsedDisc), sub);
    const taxable = Math.max(0, roundCurrency(sub - disc));
    const taxRate = cachedBusinessSettings.taxEnabled
        ? Math.max(0, Number(cachedBusinessSettings.defaultTaxRate || 0))
        : 0;
    const tax = taxRate > 0 ? roundCurrency((taxable * taxRate) / 100) : 0;
    const grandTotal = roundCurrency(taxable + tax);

    el("salePreviewSubtotal").textContent = formatMoney(sub, currency);
    el("salePreviewDiscount").textContent = formatMoney(disc, currency);
    el("salePreviewTaxRate").textContent = taxRate > 0 ? `${taxRate}%` : "Off";
    el("salePreviewTax").textContent = formatMoney(tax, currency);
    el("salePreviewTotal").textContent = formatMoney(grandTotal, currency);
}

function updatePurchasePreview() {
    let total = 0;
    document.querySelectorAll("#purchaseLinesContainer .line-item-row").forEach((row) => {
        const q = Number(row.querySelector(".line-qty").value || 0);
        const p = Number(row.querySelector(".line-price").value || 0);
        total += q * p;
    });
    el("purchasePreviewTotal").textContent = formatMoney(total);
}

export async function loadSalesView(onAuthErr) {
    try {
        const [prodRes, custRes, saleRes, settingsRes] = await Promise.all([
            fetchProducts(),
            fetchCustomers(),
            fetchSales(),
            fetchBusinessSettings()
        ]);
        cachedProducts = prodRes.data || [];
        cachedCustomers = custRes.data || [];
        if (settingsRes?.data) {
            cachedBusinessSettings = settingsRes.data;
        }

        fillSelect(el("saleCustomer"), cachedCustomers, (c) => `${c.name} (${c.phone})`, "Walk-in Customer");
        if (!el("saleLinesContainer").children.length) {
            addSaleLineRow();
        } else {
            el("saleLinesContainer").querySelectorAll(".sale-line-row").forEach((row) => {
                const sel = row.querySelector(".line-product");
                fillSelect(sel, cachedProducts.filter((p) => p.active),
                    (p) => `${p.name} (${p.sku}) — Stock: ${p.currentStock} ${p.unit}`, "Select product...");
                const prod = sel.value ? cachedProducts.find((p) => String(p.id) === sel.value) : null;
                applyProductSellingPriceToRow(row, prod || null);
            });
        }
        updateSalePreview();

        const tbody = el("salesTableBody");
        tbody.replaceChildren();
        (saleRes.data || []).forEach((s) => {
            const tr = document.createElement("tr");
            [s.invoiceNumber, s.saleDate, s.customerName, s.paymentMethod,
                formatMoney(s.totalAmount), formatMoney(s.paidAmount)].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            const tdSt = document.createElement("td");
            const b = document.createElement("span");
            b.className = `badge ${s.paymentStatus === "PAID" ? "badge-success" : "badge-warning"}`;
            b.textContent = s.paymentStatus;
            tdSt.appendChild(b);
            tr.appendChild(tdSt);

            const tdAct = document.createElement("td");
            const invBtn = document.createElement("button");
            invBtn.type = "button";
            invBtn.className = "btn btn-sm";
            invBtn.textContent = "Invoice";
            invBtn.addEventListener("click", () => openInvoiceModal(s.id));
            tdAct.appendChild(invBtn);
            tr.appendChild(tdAct);
            tbody.appendChild(tr);
        });
    } catch (err) {
        onAuthErr(err);
    }
}

async function openInvoiceModal(saleId) {
    const res = await fetchSaleInvoice(saleId);
    const inv = res.data;
    const s = inv.sale;
    const cur = inv.currencyCode || "INR";

    el("invBusinessName").textContent = inv.businessName;
    el("invBusinessMeta").textContent = `${inv.businessAddress || ""} ${inv.businessPhone ? "| Ph: " + inv.businessPhone : ""} ${inv.gstNumber ? "| GST: " + inv.gstNumber : ""}`;
    el("invNumber").textContent = s.invoiceNumber;
    el("invCustomer").textContent = s.customerName;
    el("invDateMethod").textContent = `${s.saleDate} (${s.paymentMethod})`;
    el("invStatus").textContent = s.paymentStatus;

    const tbody = el("invItemsBody");
    tbody.replaceChildren();
    s.items.forEach((it) => {
        const tr = document.createElement("tr");
        [it.productName, it.quantity, formatMoney(it.unitPrice, cur), formatMoney(it.lineTotal, cur)].forEach((v) => {
            const td = document.createElement("td");
            td.textContent = String(v);
            tr.appendChild(td);
        });
        tbody.appendChild(tr);
    });

    el("invSubtotal").textContent = formatMoney(s.subtotal, cur);
    el("invDiscount").textContent = formatMoney(s.discountAmount, cur);
    el("invTax").textContent = formatMoney(s.taxAmount, cur);
    el("invTotal").textContent = formatMoney(s.totalAmount, cur);
    el("invPaid").textContent = formatMoney(s.paidAmount, cur);
    el("invDue").textContent = formatMoney(s.balanceDue, cur);
    el("invPaymentNote").textContent = inv.upiId
        ? `UPI Payment ID: ${inv.upiId}${s.dueDate ? " | Credit Due Date: " + s.dueDate : ""}`
        : (s.dueDate ? `Credit Due Date: ${s.dueDate}` : "Thank you for your business.");

    el("invoiceModal").classList.remove("hidden");
}

export async function loadPurchasesView(onAuthErr) {
    try {
        const [prodRes, suppRes, purRes] = await Promise.all([
            fetchProducts(),
            fetchSuppliers(),
            fetchPurchases()
        ]);
        cachedProducts = prodRes.data || [];
        cachedSuppliers = suppRes.data || [];

        fillSelect(el("purSupplier"), cachedSuppliers, (s) => `${s.name} (${s.phone})`, "Select supplier...");
        if (!el("purchaseLinesContainer").children.length) {
            addLineRow("purchaseLinesContainer", "purchasePrice", updatePurchasePreview);
        } else {
            el("purchaseLinesContainer").querySelectorAll(".line-product").forEach((sel) => {
                fillSelect(sel, cachedProducts.filter((p) => p.active),
                    (p) => `${p.name} (${p.sku}) — Stock: ${p.currentStock} ${p.unit}`, "Select product...");
            });
        }
        updatePurchasePreview();

        const tbody = el("purchasesTableBody");
        tbody.replaceChildren();
        (purRes.data || []).forEach((p) => {
            const tr = document.createElement("tr");
            [p.invoiceNumber, p.purchaseDate, p.supplierName, formatMoney(p.totalAmount),
                formatMoney(p.paidAmount), formatMoney(p.balanceDue), p.paymentStatus].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            tbody.appendChild(tr);
        });
    } catch (err) {
        onAuthErr(err);
    }
}

export async function loadPartiesView(onAuthErr) {
    try {
        const [custRes, suppRes] = await Promise.all([fetchCustomers(), fetchSuppliers()]);
        cachedCustomers = custRes.data || [];
        cachedSuppliers = suppRes.data || [];

        const cBody = el("customersTableBody");
        cBody.replaceChildren();
        cachedCustomers.forEach((c) => {
            const tr = document.createElement("tr");
            [c.name, formatMoney(c.totalPurchases), formatMoney(c.totalPayments), formatMoney(c.outstandingBalance)].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            const tdAct = document.createElement("td");
            const btn = document.createElement("button");
            btn.type = "button";
            btn.className = "btn btn-sm";
            btn.textContent = "View Ledger";
            btn.addEventListener("click", async () => {
                const res = await fetchCustomerLedger(c.id);
                renderLedger(`Customer Ledger: ${c.name}`, res.data || []);
            });
            tdAct.appendChild(btn);
            tr.appendChild(tdAct);
            cBody.appendChild(tr);
        });

        const sBody = el("suppliersTableBody");
        sBody.replaceChildren();
        cachedSuppliers.forEach((s) => {
            const tr = document.createElement("tr");
            [s.name, formatMoney(s.totalPurchases), formatMoney(s.totalPaid), formatMoney(s.outstandingBalance)].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            const tdAct = document.createElement("td");
            const btn = document.createElement("button");
            btn.type = "button";
            btn.className = "btn btn-sm";
            btn.textContent = "View Ledger";
            btn.addEventListener("click", async () => {
                const res = await fetchSupplierLedger(s.id);
                renderLedger(`Supplier Ledger: ${s.name}`, res.data || []);
            });
            tdAct.appendChild(btn);
            tr.appendChild(tdAct);
            sBody.appendChild(tr);
        });
    } catch (err) {
        onAuthErr(err);
    }
}

function renderLedger(title, entries) {
    el("ledgerTitle").textContent = title;
    const tbody = el("ledgerTableBody");
    tbody.replaceChildren();
    if (!entries.length) {
        const tr = document.createElement("tr");
        const td = document.createElement("td");
        td.colSpan = 5;
        td.textContent = "No ledger transactions yet.";
        tr.appendChild(td);
        tbody.appendChild(tr);
    } else {
        entries.forEach((e) => {
            const tr = document.createElement("tr");
            [e.entryType, e.description, formatMoney(e.debitAmount), formatMoney(e.creditAmount), formatMoney(e.balanceAfter)].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            tbody.appendChild(tr);
        });
    }
    el("partyLedgerPanel").classList.remove("hidden");
}

export async function loadFinanceView(onAuthErr) {
    try {
        const [custRes, suppRes, payRes, expRes] = await Promise.all([
            fetchCustomers(),
            fetchSuppliers(),
            fetchPayments(),
            fetchExpenses()
        ]);
        cachedCustomers = custRes.data || [];
        cachedSuppliers = suppRes.data || [];
        refreshPaymentPartyOptions();

        const pBody = el("paymentsTableBody");
        pBody.replaceChildren();
        (payRes.data || []).forEach((p) => {
            const tr = document.createElement("tr");
            [p.paymentDate, p.partyType, p.partyName, p.paymentMethod, formatMoney(p.amount)].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            pBody.appendChild(tr);
        });

        const eBody = el("expensesTableBody");
        eBody.replaceChildren();
        (expRes.data || []).forEach((e) => {
            const tr = document.createElement("tr");
            [e.expenseDate, e.category, e.paymentMethod, formatMoney(e.amount), e.description || "-"].forEach((v) => {
                const td = document.createElement("td");
                td.textContent = String(v);
                tr.appendChild(td);
            });
            eBody.appendChild(tr);
        });
    } catch (err) {
        onAuthErr(err);
    }
}

function refreshPaymentPartyOptions() {
    const type = el("payPartyType").value;
    if (type === "CUSTOMER") {
        fillSelect(el("payPartySelect"), cachedCustomers,
            (c) => `${c.name} — Due: ${formatMoney(c.outstandingBalance)}`, "Select customer...");
    } else {
        fillSelect(el("payPartySelect"), cachedSuppliers,
            (s) => `${s.name} — Due: ${formatMoney(s.outstandingBalance)}`, "Select supplier...");
    }
}

export function bindErpEvents(onAuthErr) {
    el("refreshDashboardBtn").addEventListener("click", () => loadDashboardView(onAuthErr));
    el("filterProductsBtn").addEventListener("click", () => loadInventoryView(onAuthErr));
    el("prodLowStockFilter").addEventListener("change", () => loadInventoryView(onAuthErr));

    el("categoryForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const res = await createCategory({ name: el("catName").value, description: el("catDesc").value });
            el("catName").value = "";
            el("catDesc").value = "";
            showFeedback("inventoryFeedback", res.message, "success");
            await loadInventoryView(onAuthErr);
        } catch (err) {
            showFeedback("inventoryFeedback", err.message, "error");
        }
    });

    el("productForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const res = await createProduct({
                categoryId: el("prodCategory").value ? Number(el("prodCategory").value) : null,
                sku: el("prodSku").value,
                name: el("prodName").value,
                unit: el("prodUnit").value,
                purchasePrice: Number(el("prodBuyPrice").value),
                sellingPrice: Number(el("prodSellPrice").value),
                openingStock: Number(el("prodOpeningStock").value || 0),
                minStockLevel: Number(el("prodMinStock").value)
            });
            e.target.reset();
            el("prodOpeningStock").value = "0";
            el("prodMinStock").value = "5";
            showFeedback("inventoryFeedback", res.message, "success");
            await loadInventoryView(onAuthErr);
        } catch (err) {
            showFeedback("inventoryFeedback", err.message, "error");
        }
    });

    el("stockAdjustForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const res = await adjustInventoryStock({
                productId: Number(el("adjProduct").value),
                movementType: el("adjType").value,
                quantity: Number(el("adjQty").value),
                notes: el("adjNotes").value
            });
            el("adjQty").value = "";
            el("adjNotes").value = "";
            showFeedback("inventoryFeedback", res.message, "success");
            await loadInventoryView(onAuthErr);
        } catch (err) {
            showFeedback("inventoryFeedback", err.message, "error");
        }
    });

    el("addSaleLineBtn").addEventListener("click", () => addSaleLineRow());
    el("saleDiscount").addEventListener("input", updateSalePreview);
    el("saleForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const rows = [...document.querySelectorAll("#saleLinesContainer .sale-line-row")];
            if (!rows.length) {
                throw new Error("Add at least one product to the invoice.");
            }
            let subtotalCheck = 0;
            const items = rows.map((row, idx) => {
                const prodId = Number(row.querySelector(".line-product").value);
                if (!Number.isInteger(prodId) || prodId <= 0) {
                    throw new Error(`Select a valid product on row ${idx + 1}.`);
                }
                const qty = parsePositiveNumber(row.querySelector(".line-qty").value);
                if (qty === null || qty < 0.001) {
                    throw new Error(`Enter a valid positive quantity (at least 0.001) on row ${idx + 1}.`);
                }
                const priceEl = row.querySelector(".line-price");
                const unitPrice = parseNonNegativeNumber(priceEl.dataset.unitPrice || priceEl.value);
                if (unitPrice === null) {
                    throw new Error(`Selling price is missing or invalid on row ${idx + 1}.`);
                }
                subtotalCheck = roundCurrency(subtotalCheck + roundCurrency(qty * unitPrice));
                return {
                    productId: prodId,
                    quantity: Number(qty.toFixed(3))
                };
            });

            const discountRaw = el("saleDiscount").value.trim();
            const discount = discountRaw === "" ? 0 : parseNonNegativeNumber(discountRaw);
            if (discount === null) {
                throw new Error("Discount amount must be a valid non-negative number.");
            }
            if (discount > subtotalCheck) {
                throw new Error("Discount cannot exceed invoice subtotal.");
            }

            const paidRaw = el("salePaidAmount").value.trim();
            let paidAmount = null;
            if (paidRaw !== "") {
                paidAmount = parseNonNegativeNumber(paidRaw);
                if (paidAmount === null) {
                    throw new Error("Paid amount must be a valid non-negative number.");
                }
            }

            const res = await createSale({
                customerId: el("saleCustomer").value ? Number(el("saleCustomer").value) : null,
                discountAmount: roundCurrency(discount),
                paymentMethod: el("salePaymentMethod").value,
                paidAmount: paidAmount !== null ? roundCurrency(paidAmount) : null,
                notes: el("saleNotes").value,
                items
            });
            showFeedback("salesFeedback", `${res.message} (${res.data.invoiceNumber})`, "success");
            el("saleLinesContainer").replaceChildren();
            el("salePaidAmount").value = "";
            el("saleDiscount").value = "0";
            el("saleNotes").value = "";
            await loadSalesView(onAuthErr);
        } catch (err) {
            showFeedback("salesFeedback", err.message, "error");
        }
    });

    el("addPurchaseLineBtn").addEventListener("click", () => addLineRow("purchaseLinesContainer", "purchasePrice", updatePurchasePreview));
    el("purchaseForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const items = [...document.querySelectorAll("#purchaseLinesContainer .line-item-row")].map((row) => ({
                productId: Number(row.querySelector(".line-product").value),
                quantity: Number(row.querySelector(".line-qty").value),
                unitCost: Number(row.querySelector(".line-price").value)
            }));
            const res = await createPurchase({
                supplierId: Number(el("purSupplier").value),
                paidAmount: Number(el("purPaidAmount").value || 0),
                paymentMethod: el("purPayMethod").value,
                items
            });
            showFeedback("purchasesFeedback", `${res.message} (${res.data.invoiceNumber})`, "success");
            el("purchaseLinesContainer").replaceChildren();
            el("purPaidAmount").value = "0";
            await loadPurchasesView(onAuthErr);
        } catch (err) {
            showFeedback("purchasesFeedback", err.message, "error");
        }
    });

    el("customerForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const res = await createCustomer({
                name: el("custName").value,
                phone: el("custPhone").value,
                address: el("custAddress").value,
                reminderOptOut: false
            });
            e.target.reset();
            showFeedback("partiesFeedback", res.message, "success");
            await loadPartiesView(onAuthErr);
        } catch (err) {
            showFeedback("partiesFeedback", err.message, "error");
        }
    });

    el("supplierForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const res = await createSupplier({
                name: el("suppName").value,
                phone: el("suppPhone").value,
                address: el("suppAddress").value
            });
            e.target.reset();
            showFeedback("partiesFeedback", res.message, "success");
            await loadPartiesView(onAuthErr);
        } catch (err) {
            showFeedback("partiesFeedback", err.message, "error");
        }
    });

    el("closeLedgerBtn").addEventListener("click", () => el("partyLedgerPanel").classList.add("hidden"));
    el("payPartyType").addEventListener("change", refreshPaymentPartyOptions);

    el("paymentForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const res = await recordPayment({
                partyType: el("payPartyType").value,
                partyId: Number(el("payPartySelect").value),
                idempotencyKey: `ui-${Date.now()}-${Math.random().toString(16).slice(2, 6)}`,
                amount: Number(el("payAmount").value),
                paymentMethod: el("payMethod").value,
                referenceNumber: el("payRef").value
            });
            el("payAmount").value = "";
            el("payRef").value = "";
            showFeedback("financeFeedback", res.message, "success");
            await loadFinanceView(onAuthErr);
        } catch (err) {
            showFeedback("financeFeedback", err.message, "error");
        }
    });

    el("expenseForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const res = await createExpense({
                category: el("expCategory").value,
                amount: Number(el("expAmount").value),
                paymentMethod: el("expMethod").value,
                description: el("expDesc").value
            });
            e.target.reset();
            showFeedback("financeFeedback", res.message, "success");
            await loadFinanceView(onAuthErr);
        } catch (err) {
            showFeedback("financeFeedback", err.message, "error");
        }
    });

    el("closeInvoiceBtn").addEventListener("click", () => el("invoiceModal").classList.add("hidden"));
    el("printInvoiceBtn").addEventListener("click", () => window.print());

    if (el("analyticsRangeSelect")) {
        el("analyticsRangeSelect").addEventListener("change", () => loadBusinessAnalysisGraphs(onAuthErr));
    }
    if (el("refreshGraphsBtn")) {
        el("refreshGraphsBtn").addEventListener("click", () => loadBusinessAnalysisGraphs(onAuthErr));
    }
    if (el("aiChartForm")) {
        el("aiChartForm").addEventListener("submit", async (e) => {
            e.preventDefault();
            const q = el("aiChartQuestionInput").value.trim();
            if (!q) return;
            const range = el("analyticsRangeSelect")?.value || "30d";
            el("aiChartSubmitBtn").disabled = true;
            try {
                const res = await requestAiChartAnalysis(q, range);
                renderAiChartResponse(res.data);
            } catch (err) {
                onAuthErr(err);
            } finally {
                el("aiChartSubmitBtn").disabled = false;
            }
        });
    }
    document.querySelectorAll(".ai-chart-chip").forEach((chip) => {
        chip.addEventListener("click", () => {
            el("aiChartQuestionInput").value = chip.dataset.question;
            el("aiChartForm").requestSubmit();
        });
    });
}
