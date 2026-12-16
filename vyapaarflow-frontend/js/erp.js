import {
    adjustInventoryStock,
    createCategory,
    createCustomer,
    createExpense,
    createProduct,
    createPurchase,
    createSale,
    createSupplier,
    fetchCategories,
    fetchCustomerLedger,
    fetchCustomers,
    fetchDashboardAnalytics,
    fetchExpenses,
    fetchInventoryMovements,
    fetchPayments,
    fetchProducts,
    fetchPurchases,
    fetchSaleInvoice,
    fetchSales,
    fetchSupplierLedger,
    fetchSuppliers,
    recordPayment
} from "./api.js";

const el = (id) => document.getElementById(id);

let cachedProducts = [];
let cachedCustomers = [];
let cachedSuppliers = [];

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
    } catch (err) {
        onAuthErr(err);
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

function updateSalePreview() {
    let sub = 0;
    document.querySelectorAll("#saleLinesContainer .line-item-row").forEach((row) => {
        const q = Number(row.querySelector(".line-qty").value || 0);
        const p = Number(row.querySelector(".line-price").value || 0);
        sub += q * p;
    });
    const disc = Number(el("saleDiscount").value || 0);
    el("salePreviewSubtotal").textContent = formatMoney(sub);
    el("salePreviewTotal").textContent = formatMoney(Math.max(0, sub - disc));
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
        const [prodRes, custRes, saleRes] = await Promise.all([
            fetchProducts(),
            fetchCustomers(),
            fetchSales()
        ]);
        cachedProducts = prodRes.data || [];
        cachedCustomers = custRes.data || [];

        fillSelect(el("saleCustomer"), cachedCustomers, (c) => `${c.name} (${c.phone})`, "Walk-in Customer");
        if (!el("saleLinesContainer").children.length) {
            addLineRow("saleLinesContainer", "sellingPrice", updateSalePreview);
        } else {
            el("saleLinesContainer").querySelectorAll(".line-product").forEach((sel) => {
                fillSelect(sel, cachedProducts.filter((p) => p.active),
                    (p) => `${p.name} (${p.sku}) — Stock: ${p.currentStock} ${p.unit}`, "Select product...");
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

    el("addSaleLineBtn").addEventListener("click", () => addLineRow("saleLinesContainer", "sellingPrice", updateSalePreview));
    el("saleDiscount").addEventListener("input", updateSalePreview);
    el("saleForm").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
            const items = [...document.querySelectorAll("#saleLinesContainer .line-item-row")].map((row) => ({
                productId: Number(row.querySelector(".line-product").value),
                quantity: Number(row.querySelector(".line-qty").value),
                unitPrice: Number(row.querySelector(".line-price").value)
            }));
            const paidRaw = el("salePaidAmount").value.trim();
            const res = await createSale({
                customerId: el("saleCustomer").value ? Number(el("saleCustomer").value) : null,
                discountAmount: Number(el("saleDiscount").value || 0),
                paymentMethod: el("salePaymentMethod").value,
                paidAmount: paidRaw !== "" ? Number(paidRaw) : null,
                notes: el("saleNotes").value,
                items
            });
            showFeedback("salesFeedback", `${res.message} (${res.data.invoiceNumber})`, "success");
            el("saleLinesContainer").replaceChildren();
            el("salePaidAmount").value = "";
            el("saleDiscount").value = "0";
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
}
