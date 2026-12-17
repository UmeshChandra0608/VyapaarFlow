package com.vyapaarflow.demo;

import com.vyapaarflow.agent.AgentService;
import com.vyapaarflow.agent.AgentType;
import com.vyapaarflow.dto.BusinessProfileResponse;
import com.vyapaarflow.dto.BusinessSettingsResponse;
import com.vyapaarflow.dto.BusinessSettingsResponse.PaymentQrMetaRequest;
import com.vyapaarflow.dto.RegisterBusinessRequest;
import com.vyapaarflow.dto.erp.PartyDtos.CustomerRequest;
import com.vyapaarflow.dto.erp.PartyDtos.SupplierRequest;
import com.vyapaarflow.dto.erp.ProductDtos.CategoryRequest;
import com.vyapaarflow.dto.erp.ProductDtos.ProductRequest;
import com.vyapaarflow.dto.erp.ProductDtos.ProductResponse;
import com.vyapaarflow.dto.erp.TransactionDtos.*;
import com.vyapaarflow.entity.User;
import com.vyapaarflow.repository.SaleRepository;
import com.vyapaarflow.repository.UserRepository;
import com.vyapaarflow.security.AuthenticatedUser;
import com.vyapaarflow.service.*;
import com.vyapaarflow.service.ReminderService.ReminderItemDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/**
 * Repeatable, idempotent seeder that populates an isolated fictional Indian SME tenant
 * ("VyapaarFlow Demo Mart", Warangal, Telangana) exclusively when app.demo-data.enabled=true.
 * Uses only existing ERP/Agent/Reminder services so all weighted-average costs, price snapshots,
 * payment allocations, ledgers, graphs, AI answers, and reminder approvals are 100% real.
 */
@Service
public class DemoDataSeeder {

    public static final String DEMO_OWNER_EMAIL = "demo.owner@vyapaarflow.local";
    public static final String DEMO_BUSINESS_NAME = "VyapaarFlow Demo Mart";
    public static final String DEMO_SEED_MARKER_INVOICE = "DEMO-INV-01";
    private static final ZoneId BIZ_ZONE = ZoneId.of("Asia/Kolkata");
    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    public record DemoSeedSummary(
            boolean skippedAlreadySeeded,
            Long businessId,
            String ownerEmail,
            int categoriesCreated,
            int productsCreated,
            int suppliersCreated,
            int customersCreated,
            int purchasesCreated,
            int salesCreated,
            int paymentsCreated,
            int expensesCreated,
            int agentsExecuted,
            int remindersCreated
    ) {}

    private final DemoDataProperties properties;
    private final ConfigurableApplicationContext applicationContext;
    private final UserRepository userRepository;
    private final SaleRepository saleRepository;
    private final AuthService authService;
    private final BusinessService businessService;
    private final ProductService productService;
    private final SupplierService supplierService;
    private final CustomerService customerService;
    private final PurchaseService purchaseService;
    private final SaleService saleService;
    private final PaymentService paymentService;
    private final ExpenseService expenseService;
    private final AgentService agentService;
    private final ReminderService reminderService;

    public DemoDataSeeder(
            DemoDataProperties properties,
            ConfigurableApplicationContext applicationContext,
            UserRepository userRepository,
            SaleRepository saleRepository,
            AuthService authService,
            BusinessService businessService,
            ProductService productService,
            SupplierService supplierService,
            CustomerService customerService,
            PurchaseService purchaseService,
            SaleService saleService,
            PaymentService paymentService,
            ExpenseService expenseService,
            AgentService agentService,
            ReminderService reminderService) {
        this.properties = properties;
        this.applicationContext = applicationContext;
        this.userRepository = userRepository;
        this.saleRepository = saleRepository;
        this.authService = authService;
        this.businessService = businessService;
        this.productService = productService;
        this.supplierService = supplierService;
        this.customerService = customerService;
        this.purchaseService = purchaseService;
        this.saleService = saleService;
        this.paymentService = paymentService;
        this.expenseService = expenseService;
        this.agentService = agentService;
        this.reminderService = reminderService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!properties.isEnabled()) {
            return;
        }
        String password = properties.getDemoOwnerPassword();
        if (password == null || password.trim().length() < 8) {
            throw new IllegalStateException(
                    "DEMO_OWNER_PASSWORD environment variable (min 8 chars) is required when app.demo-data.enabled=true.");
        }
        DemoSeedSummary summary = seedDemoBusiness(password.trim());
        if (summary.skippedAlreadySeeded()) {
            log.info("Demo business '{}' (businessId={}) already seeded; idempotent skip completed.",
                    DEMO_BUSINESS_NAME, summary.businessId());
        } else {
            log.info("Seeded demo tenant '{}' (businessId={}): {} products, {} suppliers, {} customers, {} purchases, {} sales, {} payments, {} expenses, {} agents, {} reminders.",
                    DEMO_BUSINESS_NAME, summary.businessId(),
                    summary.productsCreated(), summary.suppliersCreated(), summary.customersCreated(),
                    summary.purchasesCreated(), summary.salesCreated(), summary.paymentsCreated(),
                    summary.expensesCreated(), summary.agentsExecuted(), summary.remindersCreated());
        }
        if (properties.isExitAfterSeed()) {
            SpringApplication.exit(applicationContext, () -> 0);
        }
    }

    @Transactional
    public DemoSeedSummary seedDemoBusiness(String rawOwnerPassword) {
        if (rawOwnerPassword == null || rawOwnerPassword.trim().length() < 8) {
            throw new IllegalArgumentException("Demo owner password must be at least 8 characters.");
        }

        Optional<User> existingUser = userRepository.findByEmailIgnoreCase(DEMO_OWNER_EMAIL);
        if (existingUser.isPresent()) {
            User existingDemoOwner = existingUser.get();
            Long existingBizId = existingDemoOwner.getBusinessId();
            if (!saleRepository.existsByBusinessIdAndInvoiceNumberIgnoreCase(existingBizId, DEMO_SEED_MARKER_INVOICE)) {
                throw new IllegalStateException(
                        "Refusing to seed demo data: account '" + DEMO_OWNER_EMAIL
                                + "' already exists (businessId=" + existingBizId
                                + ") without demo marker invoice '" + DEMO_SEED_MARKER_INVOICE + "'.");
            }
            return new DemoSeedSummary(true, existingBizId, DEMO_OWNER_EMAIL,
                    0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        authService.register(new RegisterBusinessRequest(
                DEMO_BUSINESS_NAME,
                "RETAIL",
                "9000010000",
                "Raghavendra Rao (Demo Owner)",
                DEMO_OWNER_EMAIL,
                rawOwnerPassword.trim(),
                "Station Road, Hanamkonda, Warangal, Telangana 506001"
        ));

        User demoOwner = userRepository.findByEmailIgnoreCase(DEMO_OWNER_EMAIL)
                .orElseThrow(() -> new IllegalStateException("Failed to load demo owner account."));
        Long businessId = demoOwner.getBusinessId();

        var previousAuth = SecurityContextHolder.getContext().getAuthentication();
        try {
            AuthenticatedUser principal = new AuthenticatedUser(demoOwner);
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));

            if (saleRepository.existsByBusinessIdAndInvoiceNumberIgnoreCase(businessId, DEMO_SEED_MARKER_INVOICE)) {
                return new DemoSeedSummary(true, businessId, DEMO_OWNER_EMAIL,
                        0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
            }

            configureBusinessProfileAndQr();

            Map<String, Long> cats = createCategories();
            Map<String, ProductResponse> prods = createProducts(cats);
            Map<String, Long> sups = createSuppliers();
            Map<String, Long> custs = createCustomers();

            int purchaseCount = seedPurchases(sups, prods);
            SeedSalesResult salesResult = seedSalesAndPriceHistory(custs, prods);
            int paymentCount = seedFollowUpPayments(custs, sups, salesResult);
            int expenseCount = seedExpenses();

            int agentsRun = 0;
            for (AgentType type : AgentType.values()) {
                agentService.runAgent(type.name());
                agentsRun++;
            }

            List<ReminderItemDto> reminders = reminderService.listReminders().reminders();
            if (reminders.size() >= 2) {
                // Keep majority PENDING_APPROVAL for live demo approval; move 1 to APPROVED and 1 to MANUAL_SHARED
                reminderService.approveReminder(reminders.get(0).id());
                reminderService.approveReminder(reminders.get(1).id());
                reminderService.markManuallyShared(reminders.get(1).id());
            }

            return new DemoSeedSummary(
                    false,
                    businessId,
                    DEMO_OWNER_EMAIL,
                    cats.size(),
                    prods.size(),
                    sups.size(),
                    custs.size(),
                    purchaseCount,
                    salesResult.salesCount(),
                    paymentCount,
                    expenseCount,
                    agentsRun,
                    reminders.size()
            );
        } finally {
            SecurityContextHolder.getContext().setAuthentication(previousAuth);
        }
    }

    private void configureBusinessProfileAndQr() {
        businessService.updateProfile(new BusinessProfileResponse.UpdateRequest(
                DEMO_BUSINESS_NAME,
                "RETAIL",
                "9000010000",
                DEMO_OWNER_EMAIL,
                "Station Road, Hanamkonda, Warangal, Telangana 506001",
                "36DEMOV1234F1Z5"
        ));
        businessService.updateSettings(new BusinessSettingsResponse.UpdateRequest(
                "INR",
                15,
                "demo.mart@vyapaarflow.upi",
                "VyapaarFlow Demo Mart (DEMO)",
                "DEMO DATA ONLY: Sample merchant payment instructions for mentor walkthrough.",
                true,
                new BigDecimal("5.00"),
                true,
                false
        ));
        businessService.updatePaymentQrMeta(new PaymentQrMetaRequest(
                "demo.mart@vyapaarflow.upi",
                "VyapaarFlow Demo Mart (DEMO)",
                "DEMO DATA ONLY: Sample QR for mentor evaluation."
        ));
        businessService.uploadPaymentQr(DemoQrGenerator.asMultipartFile(DemoQrGenerator.createDemoQrPngBytes()));
    }

    private Map<String, Long> createCategories() {
        Map<String, Long> map = new LinkedHashMap<>();
        String[][] defs = {
                {"Grocery", "Staples, rice, pulses, cooking oils & pantry items"},
                {"Beverages", "Tea, coffee & nutritional drinks"},
                {"Personal Care", "Soaps, oral care & grooming essentials"},
                {"Household", "Cleaners, detergents & kitchen hygiene"},
                {"Snacks", "Dry fruits, biscuits & packaged snacks"},
                {"Stationery", "Notebooks, pens & school supplies"}
        };
        for (String[] def : defs) {
            var res = productService.createCategory(new CategoryRequest(def[0], def[1]));
            map.put(def[0], res.id());
        }
        return map;
    }

    private Map<String, ProductResponse> createProducts(Map<String, Long> cats) {
        Map<String, ProductResponse> map = new LinkedHashMap<>();
        Object[][] specs = {
                // code, category, sku, name, unit, cost, sell, openingStock, minStock, active
                {"RICE5", "Grocery", "DEM-GRC-001", "Demo Rice 5kg", "BAG", "250.00", "320.00", "40", "12", true},
                {"DAL1", "Grocery", "DEM-GRC-002", "Toor Dal 1kg", "PKT", "105.00", "148.00", "45", "15", true},
                {"OIL1", "Grocery", "DEM-GRC-003", "Sunflower Oil 1L", "PKT", "112.00", "145.00", "50", "18", true},
                {"ATTA5", "Grocery", "DEM-GRC-004", "Whole Wheat Atta 5kg", "BAG", "185.00", "245.00", "30", "10", true},
                {"GHEE500", "Grocery", "DEM-GRC-005", "Cow Ghee 500ml Jar", "JAR", "265.00", "335.00", "10", "10", true},
                {"OLIVE", "Grocery", "DEM-GRC-006", "Olive Oil 500ml", "BTL", "400.00", "520.00", "4", "5", true},
                {"TEA500", "Beverages", "DEM-BEV-001", "Masala Tea 500g", "PKT", "180.00", "240.00", "35", "12", true},
                {"COFFEE", "Beverages", "DEM-BEV-002", "Instant Coffee 100g", "JAR", "155.00", "215.00", "25", "8", true},
                {"GREENTEA", "Beverages", "DEM-BEV-003", "Green Tea 25 Bags", "BOX", "120.00", "165.00", "10", "10", true},
                {"BADAM", "Beverages", "DEM-BEV-004", "Badam Drink Mix 500g", "JAR", "200.00", "275.00", "20", "6", true},
                {"SOAP", "Personal Care", "DEM-PRC-001", "Herbal Bath Soap 4x100g", "PKT", "100.00", "140.00", "45", "12", true},
                {"PASTE", "Personal Care", "DEM-PRC-002", "Toothpaste 200g", "PCS", "74.00", "105.00", "45", "15", true},
                {"HAIROIL", "Personal Care", "DEM-PRC-003", "Herbal Hair Oil 200ml", "BTL", "88.00", "125.00", "30", "10", true},
                {"SHAMPOO", "Personal Care", "DEM-PRC-004", "Milk Protein Shampoo 340ml", "BTL", "205.00", "280.00", "25", "8", true},
                {"DETERGENT", "Household", "DEM-HHD-001", "Laundry Detergent 1kg", "PKT", "105.00", "145.00", "40", "12", true},
                {"DISHWASH", "Household", "DEM-HHD-002", "Dishwash Liquid 500ml", "BTL", "82.00", "115.00", "35", "10", true},
                {"CLEANER", "Household", "DEM-HHD-003", "Floor Cleaner 1L", "BTL", "130.00", "180.00", "8", "6", true},
                {"GARBAGE", "Household", "DEM-HHD-004", "Biodegradable Garbage Bags 30pk", "PKT", "60.00", "95.00", "30", "10", true},
                {"CASHEW", "Snacks", "DEM-SNK-001", "Cashew Nuts 250g", "PKT", "195.00", "265.00", "8", "8", true},
                {"BISCUIT", "Snacks", "DEM-SNK-002", "Cream Biscuits Family Pack", "PKT", "40.00", "60.00", "60", "20", true},
                {"MANGOPULP", "Snacks", "DEM-SNK-003", "Seasonal Mango Pulp 1kg", "TIN", "120.00", "160.00", "5", "5", false},
                {"NOTEBOOK", "Stationery", "DEM-STN-001", "Spiral Notebook A4", "PCS", "48.00", "75.00", "40", "15", true},
                {"GIFTBOX", "Stationery", "DEM-STN-002", "Festival Gift Box 2025", "BOX", "300.00", "420.00", "3", "5", false}
        };
        for (Object[] s : specs) {
            ProductResponse created = productService.createProduct(new ProductRequest(
                    cats.get((String) s[1]),
                    (String) s[2],
                    null,
                    (String) s[3],
                    "Demo catalog item — " + s[1],
                    (String) s[4],
                    new BigDecimal((String) s[5]),
                    new BigDecimal((String) s[6]),
                    new BigDecimal((String) s[7]),
                    new BigDecimal((String) s[8])
            ));
            if (!((Boolean) s[9])) {
                productService.deactivateProduct(created.id());
            }
            map.put((String) s[0], productService.getProduct(created.id()));
        }
        return map;
    }

    private Map<String, Long> createSuppliers() {
        Map<String, Long> map = new LinkedHashMap<>();
        String[][] defs = {
                {"AGRO", "Telangana Agro Wholesalers", "9000020101", "agro.demo@example.test", "APMC Market Yard, Warangal", "36DEMOA0001A1Z1"},
                {"FMCG", "Deccan FMCG Distributors", "9000020102", "deccan.demo@example.test", "Subedari Cross, Hanamkonda", "36DEMOD0002B1Z2"},
                {"BEV", "Kakatiya Beverage Supply", "9000020103", "kakatiya.demo@example.test", "MG Road, Warangal", "36DEMOK0003C1Z3"},
                {"CARE", "Godavari Personal Care Agencies", "9000020104", "godavari.demo@example.test", "Kazipet Main Road", "36DEMOG0004D1Z4"},
                {"OILMILL", "South India Oil & Spices Mill", "9000020105", "oilmill.demo@example.test", "Industrial Estate, Warangal", "36DEMOO0005E1Z5"},
                {"PAPER", "Warangal Paper & Stationery Co.", "9000020106", "stationery.demo@example.test", "Chowrastha Bazaar, Warangal", "36DEMOW0006F1Z6"}
        };
        for (String[] d : defs) {
            map.put(d[0], supplierService.createSupplier(new SupplierRequest(d[1], d[2], d[3], d[4], d[5])).id());
        }
        return map;
    }

    private Map<String, Long> createCustomers() {
        Map<String, Long> map = new LinkedHashMap<>();
        Object[][] defs = {
                {"LAKSHMI", "Lakshmi Kiranam", "9000010101", "lakshmi.demo@example.test", "Kazipet Road, Warangal", false},
                {"SRISAI", "Sri Sai Tiffin Center", "9000010102", "srisai.demo@example.test", "Bus Stand Colony, Hanamkonda", false},
                {"VIJAYA", "Vijaya Super Bazaar", "9000010103", "vijaya.demo@example.test", "Nakkalagutta, Warangal", false},
                {"NAGARJUNA", "Nagarjuna Canteen", "9000010104", "nagarjuna.demo@example.test", "NIT Campus Road, Warangal", false},
                {"ANAND", "Anand Provision Store", "9000010105", "anand.demo@example.test", "Jangaon Highway, Warangal", false},
                {"BALAJI", "Balaji Sweets & Bakery", "9000010106", "balaji.demo@example.test", "Station Road, Warangal", false},
                {"HOSTEL", "Hanamkonda Hostel Mess (Opt-Out)", "9000010107", "hostel.demo@example.test", "Vidyaranyapuri, Hanamkonda", true},
                {"PADMA", "Padma General Store", "9000010108", "padma.demo@example.test", "Narsampet Road, Warangal", false},
                {"RAMARAO", "Rama Rao Household", "9000010109", "ramarao.demo@example.test", "Lashkar Bazaar, Hanamkonda", false},
                {"VENKATESH", "Venkatesh Medical & General", "9000010110", "venkatesh.demo@example.test", "MGM Hospital Road, Warangal", false},
                {"SRINIVAS", "Srinivas Stationery Hub", "9000010111", "srinivas.demo@example.test", "Bheemaram, Hanamkonda", false}
        };
        for (Object[] d : defs) {
            var res = customerService.createCustomer(new CustomerRequest(
                    (String) d[1], (String) d[2], (String) d[3], (String) d[4], (Boolean) d[5]));
            map.put((String) d[0], res.id());
        }
        return map;
    }

    private int seedPurchases(Map<String, Long> sups, Map<String, ProductResponse> prods) {
        LocalDate today = LocalDate.now(BIZ_ZONE);
        int count = 0;

        // 17 historical purchases spanning 12 months with varied payment statuses (PAID / PARTIAL / UNPAID)
        count += recPur("DEMO-PUR-01", sups.get("AGRO"), today.minusMonths(11).withDayOfMonth(5), "BANK_TRANSFER", "8000.00",
                List.of(pline(prods.get("RICE5"), "40", "252.00"), pline(prods.get("DAL1"), "40", "105.00")));
        count += recPur("DEMO-PUR-02", sups.get("OILMILL"), today.minusMonths(10).withDayOfMonth(8), "UPI", "6500.00",
                List.of(pline(prods.get("OIL1"), "60", "112.00"), pline(prods.get("GHEE500"), "12", "265.00")));
        count += recPur("DEMO-PUR-03", sups.get("BEV"), today.minusMonths(9).withDayOfMonth(10), "BANK_TRANSFER", "5000.00",
                List.of(pline(prods.get("TEA500"), "35", "180.00"), pline(prods.get("COFFEE"), "20", "156.00")));
        count += recPur("DEMO-PUR-04", sups.get("CARE"), today.minusMonths(8).withDayOfMonth(12), "CASH", "4500.00",
                List.of(pline(prods.get("SOAP"), "35", "100.00"), pline(prods.get("PASTE"), "40", "74.00")));
        count += recPur("DEMO-PUR-05", sups.get("FMCG"), today.minusMonths(7).withDayOfMonth(6), "BANK_TRANSFER", "5000.00",
                List.of(pline(prods.get("DETERGENT"), "40", "104.00"), pline(prods.get("DISHWASH"), "40", "82.00")));
        count += recPur("DEMO-PUR-06", sups.get("PAPER"), today.minusMonths(6).withDayOfMonth(14), "UPI", "2400.00",
                List.of(pline(prods.get("NOTEBOOK"), "50", "48.00"))); // Fully PAID at purchase
        count += recPur("DEMO-PUR-07", sups.get("AGRO"), today.minusMonths(5).withDayOfMonth(4), "BANK_TRANSFER", "9000.00",
                List.of(pline(prods.get("RICE5"), "45", "258.00"), pline(prods.get("ATTA5"), "40", "188.00")));
        count += recPur("DEMO-PUR-08", sups.get("OILMILL"), today.minusMonths(4).withDayOfMonth(11), "UPI", "4000.00",
                List.of(pline(prods.get("OIL1"), "50", "115.00"), pline(prods.get("OLIVE"), "8", "400.00")));
        count += recPur("DEMO-PUR-09", sups.get("FMCG"), today.minusMonths(3).withDayOfMonth(9), "CASH", "4200.00",
                List.of(pline(prods.get("BISCUIT"), "80", "40.00"), pline(prods.get("GARBAGE"), "40", "60.00"), pline(prods.get("CLEANER"), "12", "130.00")));
        count += recPur("DEMO-PUR-10", sups.get("BEV"), today.minusMonths(2).withDayOfMonth(7), "BANK_TRANSFER", "4000.00",
                List.of(pline(prods.get("TEA500"), "30", "184.00"), pline(prods.get("GREENTEA"), "12", "120.00"), pline(prods.get("BADAM"), "20", "198.00")));
        count += recPur("DEMO-PUR-11", sups.get("CARE"), today.minusMonths(2).withDayOfMonth(18), "UPI", "3000.00",
                List.of(pline(prods.get("HAIROIL"), "35", "88.00"), pline(prods.get("SHAMPOO"), "25", "205.00")));
        count += recPur("DEMO-PUR-12", sups.get("AGRO"), today.minusMonths(1).withDayOfMonth(6), "BANK_TRANSFER", "7000.00",
                List.of(pline(prods.get("RICE5"), "50", "262.00"), pline(prods.get("DAL1"), "50", "112.00")));
        count += recPur("DEMO-PUR-13", sups.get("FMCG"), today.minusMonths(1).withDayOfMonth(16), "UPI", "0.00",
                List.of(pline(prods.get("CASHEW"), "14", "198.00"), pline(prods.get("BISCUIT"), "60", "41.00")));
        count += recPur("DEMO-PUR-14", sups.get("OILMILL"), today.minusDays(18), "BANK_TRANSFER", "4000.00",
                List.of(pline(prods.get("OIL1"), "60", "116.00"), pline(prods.get("ATTA5"), "35", "190.00")));
        count += recPur("DEMO-PUR-15", sups.get("CARE"), today.minusDays(10), "BANK_TRANSFER", "0.00",
                List.of(pline(prods.get("SOAP"), "35", "102.00"), pline(prods.get("PASTE"), "35", "76.00")));
        count += recPur("DEMO-PUR-16", sups.get("BEV"), today.minusDays(5), "UPI", "2500.00",
                List.of(pline(prods.get("TEA500"), "30", "186.00"), pline(prods.get("COFFEE"), "20", "160.00")));
        count += recPur("DEMO-PUR-17", sups.get("AGRO"), today.minusDays(3), "BANK_TRANSFER", "12000.00",
                List.of(pline(prods.get("RICE5"), "80", "264.00"), pline(prods.get("DAL1"), "70", "114.00"), pline(prods.get("DETERGENT"), "60", "106.00")));
        count += recPur("DEMO-PUR-18", sups.get("OILMILL"), today.minusDays(2), "UPI", "6000.00",
                List.of(pline(prods.get("OIL1"), "60", "116.00"), pline(prods.get("ATTA5"), "45", "190.00"), pline(prods.get("TEA500"), "40", "185.00")));

        return count;
    }

    private PurchaseLineRequest pline(ProductResponse prod, String qty, String unitCost) {
        return new PurchaseLineRequest(prod.id(), new BigDecimal(qty), new BigDecimal(unitCost));
    }

    private int recPur(
            String invNo, Long suppId, LocalDate date, String method, String paid, List<PurchaseLineRequest> items) {
        purchaseService.createPurchase(new PurchaseRequest(
                suppId, invNo, date, BigDecimal.ZERO, new BigDecimal(paid), method,
                "Demo Purchase " + invNo, items));
        return 1;
    }

    private record SeedSalesResult(
            int salesCount,
            Long lakshmiInvPartialId,
            Long saiSaiInvPartialId
    ) {}

    private SeedSalesResult seedSalesAndPriceHistory(Map<String, Long> custs, Map<String, ProductResponse> prods) {
        LocalDate today = LocalDate.now(BIZ_ZONE);
        int count = 0;

        // Months -11 to -4 (historical Demo Rice 5kg selling price = 320.00 snapshot)
        createSale("DEMO-INV-01", custs.get("PADMA"), today.minusMonths(11).withDayOfMonth(18), null, "CASH", null, "0",
                List.of(sline(prods.get("RICE5"), "10"), sline(prods.get("DAL1"), "14")));
        count++;
        createSale("DEMO-INV-02", custs.get("RAMARAO"), today.minusMonths(10).withDayOfMonth(20), null, "UPI", null, "25.00",
                List.of(sline(prods.get("OIL1"), "12"), sline(prods.get("GHEE500"), "2"), sline(prods.get("TEA500"), "6")));
        count++;
        // Old overdue invoice (due 98 days ago) -> 90+ Days receivables bucket
        createSale("DEMO-INV-03", custs.get("LAKSHMI"), today.minusMonths(4).withDayOfMonth(5), today.minusDays(98), "CREDIT", "500.00", "0",
                List.of(sline(prods.get("RICE5"), "10"), sline(prods.get("DAL1"), "15")));
        count++;
        createSale("DEMO-INV-04", custs.get("VENKATESH"), today.minusMonths(9).withDayOfMonth(22), null, "UPI", null, "0",
                List.of(sline(prods.get("SOAP"), "18"), sline(prods.get("PASTE"), "20"), sline(prods.get("HAIROIL"), "10")));
        count++;
        createSale("DEMO-INV-05", custs.get("SRINIVAS"), today.minusMonths(8).withDayOfMonth(19), null, "CASH", null, "0",
                List.of(sline(prods.get("NOTEBOOK"), "25"), sline(prods.get("BISCUIT"), "20")));
        count++;
        createSale("DEMO-INV-06", custs.get("PADMA"), today.minusMonths(7).withDayOfMonth(15), null, "BANK_TRANSFER", null, "50.00",
                List.of(sline(prods.get("DETERGENT"), "16"), sline(prods.get("DISHWASH"), "14"), sline(prods.get("TEA500"), "10")));
        count++;
        createSale("DEMO-INV-07", custs.get("RAMARAO"), today.minusMonths(6).withDayOfMonth(21), null, "UPI", null, "0",
                List.of(sline(prods.get("RICE5"), "8"), sline(prods.get("ATTA5"), "10"), sline(prods.get("COFFEE"), "8")));
        count++;
        createSale("DEMO-INV-08", custs.get("PADMA"), today.minusMonths(5).withDayOfMonth(17), null, "CASH", null, "0",
                List.of(sline(prods.get("RICE5"), "10"), sline(prods.get("OIL1"), "18"), sline(prods.get("SOAP"), "12")));
        count++;

        // Update Demo Rice 5kg sellingPrice from 320.00 -> 350.00 BEFORE recent months (historical snapshot demo!)
        ProductResponse rice = prods.get("RICE5");
        productService.updateProduct(rice.id(), new ProductRequest(
                rice.categoryId(), rice.sku(), rice.barcode(), rice.name(), rice.description(),
                rice.unit(), rice.purchasePrice(), new BigDecimal("350.00"), rice.currentStock(), rice.minStockLevel()));

        // Vijaya Super Bazaar -> 72 days overdue (61-90 Days bucket)
        createSale("DEMO-INV-09", custs.get("VIJAYA"), today.minusDays(87), today.minusDays(72), "CREDIT", "1000.00", "0",
                List.of(sline(prods.get("RICE5"), "12"), sline(prods.get("OIL1"), "18"), sline(prods.get("TEA500"), "10")));
        count++;

        // Month -3 (peak quarter festive spike!)
        createSale("DEMO-INV-10", custs.get("PADMA"), today.minusMonths(3).withDayOfMonth(14), null, "UPI", null, "150.00",
                List.of(sline(prods.get("RICE5"), "16"), sline(prods.get("GHEE500"), "6"), sline(prods.get("OLIVE"), "4")));
        count++;
        createSale("DEMO-INV-11", custs.get("VENKATESH"), today.minusMonths(3).withDayOfMonth(24), null, "BANK_TRANSFER", null, "0",
                List.of(sline(prods.get("SHAMPOO"), "12"), sline(prods.get("BADAM"), "10"), sline(prods.get("GARBAGE"), "14")));
        count++;
        // Sri Sai Tiffin Center -> 45 days overdue partial credit (31-60 Days bucket)
        SaleResponse saiOverdue = createSale("DEMO-INV-12", custs.get("SRISAI"), today.minusDays(60), today.minusDays(45), "CREDIT", "1200.00", "0",
                List.of(sline(prods.get("RICE5"), "8"), sline(prods.get("DAL1"), "14"), sline(prods.get("OIL1"), "12")));
        count++;

        // Month -2
        createSale("DEMO-INV-13", custs.get("RAMARAO"), today.minusMonths(2).withDayOfMonth(10), null, "CASH", null, "0",
                List.of(sline(prods.get("ATTA5"), "14"), sline(prods.get("TEA500"), "12"), sline(prods.get("BISCUIT"), "24")));
        count++;
        createSale("DEMO-INV-14", custs.get("SRINIVAS"), today.minusMonths(2).withDayOfMonth(22), null, "UPI", null, "50.00",
                List.of(sline(prods.get("NOTEBOOK"), "22"), sline(prods.get("COFFEE"), "8"), sline(prods.get("GREENTEA"), "4")));
        count++;

        // Month -1 (previous month benchmark for MoM growth/comparison)
        createSale("DEMO-INV-15", custs.get("PADMA"), today.minusMonths(1).withDayOfMonth(4), null, "UPI", null, "100.00",
                List.of(sline(prods.get("RICE5"), "16"), sline(prods.get("OIL1"), "20"), sline(prods.get("DAL1"), "16")));
        count++;
        createSale("DEMO-INV-16", custs.get("VENKATESH"), today.minusMonths(1).withDayOfMonth(11), null, "BANK_TRANSFER", null, "0",
                List.of(sline(prods.get("SOAP"), "20"), sline(prods.get("PASTE"), "22"), sline(prods.get("DETERGENT"), "16")));
        count++;
        createSale("DEMO-INV-17", custs.get("BALAJI"), today.minusDays(39), today.minusDays(24), "CREDIT", "800.00", "0",
                List.of(sline(prods.get("GHEE500"), "5"), sline(prods.get("CASHEW"), "6"), sline(prods.get("BISCUIT"), "24")));
        count++;
        SaleResponse lakshmiSecond = createSale("DEMO-INV-18", custs.get("LAKSHMI"), today.minusDays(35), today.minusDays(20), "CREDIT", "0.00", "0",
                List.of(sline(prods.get("ATTA5"), "10"), sline(prods.get("TEA500"), "10"), sline(prods.get("DISHWASH"), "12")));
        count++;
        createSale("DEMO-INV-19", custs.get("RAMARAO"), today.minusMonths(1).withDayOfMonth(25), null, "CASH", null, "0",
                List.of(sline(prods.get("HAIROIL"), "12"), sline(prods.get("SHAMPOO"), "8"), sline(prods.get("CLEANER"), "5")));
        count++;

        // Last 30 days & Current Month realistic retail + wholesale cadence
        createSale("DEMO-INV-20", custs.get("ANAND"), today.minusDays(25), today.minusDays(10), "CREDIT", "500.00", "0",
                List.of(sline(prods.get("DAL1"), "14"), sline(prods.get("OIL1"), "12"), sline(prods.get("DETERGENT"), "10")));
        count++;
        createSale("DEMO-INV-21", custs.get("HOSTEL"), today.minusDays(25), today.minusDays(10), "CREDIT", "600.00", "0",
                List.of(sline(prods.get("RICE5"), "8"), sline(prods.get("DAL1"), "14")));
        count++;
        createSale("DEMO-INV-22", custs.get("PADMA"), today.minusDays(22), null, "UPI", null, "120.00",
                List.of(sline(prods.get("RICE5"), "14"), sline(prods.get("TEA500"), "12"), sline(prods.get("BISCUIT"), "26")));
        count++;
        createSale("DEMO-INV-23", custs.get("BALAJI"), today.minusDays(19), today.minusDays(4), "CREDIT", "600.00", "0",
                List.of(sline(prods.get("GHEE500"), "4"), sline(prods.get("CASHEW"), "6")));
        count++;
        createSale("DEMO-INV-24", custs.get("VENKATESH"), today.minusDays(16), null, "CASH", null, "0",
                List.of(sline(prods.get("SOAP"), "16"), sline(prods.get("SHAMPOO"), "10"), sline(prods.get("BADAM"), "8")));
        count++;
        createSale("DEMO-INV-25", custs.get("SRINIVAS"), today.minusDays(14), null, "UPI", null, "50.00",
                List.of(sline(prods.get("NOTEBOOK"), "20"), sline(prods.get("GREENTEA"), "5")));
        count++;
        createSale("DEMO-INV-26", custs.get("PADMA"), today.minusDays(12), null, "BANK_TRANSFER", null, "150.00",
                List.of(sline(prods.get("RICE5"), "32"), sline(prods.get("OIL1"), "35"), sline(prods.get("DAL1"), "30")));
        count++;
        createSale("DEMO-INV-27", custs.get("VIJAYA"), today.minusDays(10), null, "UPI", null, "200.00",
                List.of(sline(prods.get("RICE5"), "26"), sline(prods.get("COFFEE"), "18"), sline(prods.get("DISHWASH"), "24")));
        count++;
        createSale("DEMO-INV-28", null, today.minusDays(9), null, "CASH", null, "0",
                List.of(sline(prods.get("BISCUIT"), "20"), sline(prods.get("PASTE"), "12")));
        count++;
        createSale("DEMO-INV-29", custs.get("NAGARJUNA"), today.minusDays(8), today.plusDays(7), "CREDIT", "0.00", "0",
                List.of(sline(prods.get("RICE5"), "12"), sline(prods.get("OIL1"), "16"), sline(prods.get("TEA500"), "10")));
        count++;
        createSale("DEMO-INV-30", custs.get("VENKATESH"), today.minusDays(7), null, "UPI", null, "0",
                List.of(sline(prods.get("HAIROIL"), "10"), sline(prods.get("SOAP"), "14"), sline(prods.get("OLIVE"), "4")));
        count++;
        createSale("DEMO-INV-31", null, today.minusDays(6), null, "UPI", null, "25.00",
                List.of(sline(prods.get("GHEE500"), "2"), sline(prods.get("BADAM"), "6")));
        count++;
        createSale("DEMO-INV-32", custs.get("PADMA"), today.minusDays(5), null, "BANK_TRANSFER", null, "100.00",
                List.of(sline(prods.get("DETERGENT"), "32"), sline(prods.get("CLEANER"), "6"), sline(prods.get("ATTA5"), "28")));
        count++;
        createSale("DEMO-INV-33", custs.get("RAMARAO"), today.minusDays(4), null, "UPI", null, "75.00",
                List.of(sline(prods.get("RICE5"), "14"), sline(prods.get("ATTA5"), "12"), sline(prods.get("GREENTEA"), "4")));
        count++;
        createSale("DEMO-INV-34", custs.get("SRISAI"), today.minusDays(3), today.plusDays(12), "CREDIT", "1000.00", "0",
                List.of(sline(prods.get("DAL1"), "14"), sline(prods.get("OIL1"), "16")));
        count++;
        createSale("DEMO-INV-35", null, today.minusDays(2), null, "CASH", null, "0",
                List.of(sline(prods.get("OLIVE"), "4"), sline(prods.get("CASHEW"), "4")));
        count++;
        createSale("DEMO-INV-36", custs.get("VENKATESH"), today.minusDays(1), null, "UPI", null, "60.00",
                List.of(sline(prods.get("SHAMPOO"), "8"), sline(prods.get("GARBAGE"), "16"), sline(prods.get("CLEANER"), "5")));
        count++;

        // Today's sales (Cash + UPI + Credit) so Today's Sales KPI & Daily Business Summary shine
        createSale("DEMO-INV-37", custs.get("PADMA"), today, null, "UPI", null, "100.00",
                List.of(sline(prods.get("RICE5"), "20"), sline(prods.get("TEA500"), "22"), sline(prods.get("DAL1"), "20")));
        count++;
        createSale("DEMO-INV-38", null, today, null, "CASH", null, "0",
                List.of(sline(prods.get("BISCUIT"), "18"), sline(prods.get("COFFEE"), "8"), sline(prods.get("PASTE"), "10")));
        count++;
        createSale("DEMO-INV-39", custs.get("ANAND"), today, today.plusDays(10), "CREDIT", "500.00", "0",
                List.of(sline(prods.get("ATTA5"), "10"), sline(prods.get("DETERGENT"), "10"), sline(prods.get("GREENTEA"), "5")));
        count++;

        // Settled credit sale via PaymentService
        SaleResponse settledCredit = createSale("DEMO-INV-40", custs.get("RAMARAO"), today.minusDays(8), today, "CREDIT", "0.00", "0",
                List.of(sline(prods.get("RICE5"), "6"), sline(prods.get("OIL1"), "10")));
        count++;
        paymentService.recordPayment(new PaymentRequest(
                "CUSTOMER", custs.get("RAMARAO"), settledCredit.id(),
                "DEMO-PAY-SETTLE-40", settledCredit.totalAmount(), "UPI", "UTR-DEMO-040",
                today.minusDays(2), "Full settlement of DEMO-INV-40"
        ));

        return new SeedSalesResult(count, lakshmiSecond.id(), saiOverdue.id());
    }

    private SaleLineRequest sline(ProductResponse prod, String qty) {
        return new SaleLineRequest(prod.id(), new BigDecimal(qty), null);
    }

    private SaleResponse createSale(
            String invNo, Long customerId, LocalDate saleDate, LocalDate dueDate,
            String method, String paidAmountStr, String discountStr, List<SaleLineRequest> items) {
        return saleService.createSale(new SaleRequest(
                customerId,
                invNo,
                saleDate,
                new BigDecimal(discountStr),
                null,
                method,
                paidAmountStr != null ? new BigDecimal(paidAmountStr) : null,
                dueDate,
                "Demo Invoice " + invNo,
                items
        ));
    }

    private int seedFollowUpPayments(
            Map<String, Long> custs, Map<String, Long> sups, SeedSalesResult salesResult) {
        LocalDate today = LocalDate.now(BIZ_ZONE);
        int count = 0;

        paymentService.recordPayment(new PaymentRequest(
                "CUSTOMER", custs.get("LAKSHMI"), salesResult.lakshmiInvPartialId(),
                "DEMO-PAY-CUST-01", new BigDecimal("750.00"), "UPI", "UTR-DEMO-101",
                today.minusDays(6), "Partial UPI collection against overdue balance"
        ));
        count++;

        paymentService.recordPayment(new PaymentRequest(
                "CUSTOMER", custs.get("SRISAI"), salesResult.saiSaiInvPartialId(),
                "DEMO-PAY-CUST-02", new BigDecimal("950.00"), "CASH", "RCPT-DEMO-102",
                today.minusDays(2), "Partial cash receipt from Sri Sai Tiffin Center"
        ));
        count++;

        paymentService.recordPayment(new PaymentRequest(
                "CUSTOMER", custs.get("VIJAYA"), null,
                "DEMO-PAY-CUST-03", new BigDecimal("1500.00"), "BANK_TRANSFER", "NEFT-DEMO-103",
                today.minusDays(9), "FIFO credit allocation from Vijaya Super Bazaar"
        ));
        count++;

        // Supplier partial payments
        paymentService.recordPayment(new PaymentRequest(
                "SUPPLIER", sups.get("AGRO"), null,
                "DEMO-PAY-SUP-01", new BigDecimal("7500.00"), "BANK_TRANSFER", "NEFT-SUP-201",
                today.minusDays(14), "Partial settlement to Telangana Agro Wholesalers"
        ));
        count++;

        paymentService.recordPayment(new PaymentRequest(
                "SUPPLIER", sups.get("OILMILL"), null,
                "DEMO-PAY-SUP-02", new BigDecimal("4500.00"), "UPI", "UTR-SUP-202",
                today.minusDays(7), "Partial settlement to South India Oil & Spices Mill"
        ));
        count++;

        paymentService.recordPayment(new PaymentRequest(
                "SUPPLIER", sups.get("FMCG"), null,
                "DEMO-PAY-SUP-03", new BigDecimal("3500.00"), "BANK_TRANSFER", "NEFT-SUP-203",
                today.minusDays(3), "Partial payment to Deccan FMCG Distributors"
        ));
        count++;

        return count;
    }

    private int seedExpenses() {
        LocalDate today = LocalDate.now(BIZ_ZONE);
        LocalDate monthStart = today.withDayOfMonth(1);
        Object[][] rows = {
                // Historical 12-month Rent & Operating Expenses
                {"Rent", "9500.00", today.minusMonths(9).withDayOfMonth(2), "BANK_TRANSFER", "Shop rent (historical)"},
                {"Rent", "9500.00", today.minusMonths(6).withDayOfMonth(2), "BANK_TRANSFER", "Shop rent (historical)"},
                {"Staff Salaries", "12000.00", today.minusMonths(4).withDayOfMonth(5), "BANK_TRANSFER", "Store staff payroll"},
                {"Electricity", "1800.00", today.minusMonths(3).withDayOfMonth(9), "UPI", "Shop power bill"},
                {"Transport", "1600.00", today.minusMonths(2).withDayOfMonth(12), "CASH", "Wholesale goods delivery freight"},
                // Previous month baseline (intentionally lower than current month spikes for EXPENSE_MONITOR!)
                {"Rent", "9500.00", today.minusMonths(1).withDayOfMonth(2), "BANK_TRANSFER", "Shop rent — Hanamkonda premises"},
                {"Staff Salaries", "12500.00", today.minusMonths(1).withDayOfMonth(5), "BANK_TRANSFER", "Store billing & helper salaries"},
                {"Electricity", "1600.00", today.minusMonths(1).withDayOfMonth(9), "UPI", "Previous month electricity bill"},
                {"Transport", "1500.00", today.minusMonths(1).withDayOfMonth(14), "CASH", "Local tempo & loading freight"},
                {"Packaging", "950.00", today.minusMonths(1).withDayOfMonth(16), "CASH", "Carry bags & wholesale sacks"},
                {"Marketing", "1000.00", today.minusMonths(1).withDayOfMonth(20), "UPI", "Neighborhood flyer campaign"},
                // Current month operating expenses (realistic Kirana scale -> healthy positive net operating profit + clear MoM spikes)
                {"Rent", "7500.00", monthStart.plusDays(Math.min(1, today.getDayOfMonth() - 1)), "BANK_TRANSFER", "Monthly shop rent"},
                {"Staff Salaries", "9500.00", monthStart.plusDays(Math.min(4, today.getDayOfMonth() - 1)), "BANK_TRANSFER", "Monthly staff salaries"},
                {"Electricity", "2450.00", monthStart.plusDays(Math.min(7, today.getDayOfMonth() - 1)), "UPI", "Commercial freezer + lighting surge (+53% MoM)"},
                {"Transport", "2350.00", monthStart.plusDays(Math.min(9, today.getDayOfMonth() - 1)), "CASH", "Bulk restocking freight surge (+57% MoM)"},
                {"Packaging", "1100.00", monthStart.plusDays(Math.min(10, today.getDayOfMonth() - 1)), "CASH", "Retail pouches & wholesale cartons"},
                {"Internet", "699.00", monthStart.plusDays(Math.min(6, today.getDayOfMonth() - 1)), "UPI", "Store fiber broadband & POS line"},
                {"Maintenance", "750.00", monthStart.plusDays(Math.min(11, today.getDayOfMonth() - 1)), "CASH", "Weighing scale calibration & shelf repair"},
                {"Marketing", "1850.00", today, "UPI", "Festive discount banners & local promotion (+85% MoM)"},
                {"Miscellaneous", "450.00", today, "CASH", "Store stationery & cleaning consumables"}
        };
        for (Object[] r : rows) {
            LocalDate date = (LocalDate) r[2];
            if (date.isAfter(today)) {
                date = today;
            }
            expenseService.createExpense(new ExpenseRequest(
                    (String) r[0],
                    new BigDecimal((String) r[1]),
                    date,
                    (String) r[3],
                    (String) r[4]
            ));
        }
        return rows.length;
    }
}
