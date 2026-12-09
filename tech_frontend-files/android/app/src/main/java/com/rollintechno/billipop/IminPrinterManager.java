package com.rollintechno.billipop;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import com.imin.printerlib.IminPrintUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dedicated Java Printer Manager for iMin M2 Max 58mm Thermal POS Terminal.
 * Uses official iMin Printer SDK V1 (IminPrintUtils) with USB connection.
 */
public class IminPrinterManager {
    private static final String TAG = "IminPrinterManager";
    private static final String ACTION_USB_PERMISSION = "com.android.example.USB_PERMISSION";
    private static IminPrinterManager instance;

    private Context appContext;
    private IminPrintUtils iminPrintUtils;
    private static final long DEBOUNCE_TIME_MS = 1500;
    private volatile long lastPrintTime = 0;
    private volatile boolean isInitialized = false;
    private final AtomicBoolean isPrinting = new AtomicBoolean(false);
    private final AtomicBoolean isPermissionRequested = new AtomicBoolean(false);
    private boolean isReceiverRegistered = false;
    private BroadcastReceiver usbReceiver;

    private final ExecutorService printerExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface PrintCallback {
        void onResult(boolean success, int status, String message);
    }

    private IminPrinterManager() {}

    public static synchronized IminPrinterManager getInstance() {
        if (instance == null) {
            instance = new IminPrinterManager();
        }
        return instance;
    }

    /**
     * Initializes the built-in printer hardware safely on a background thread.
     * Checks existing USB permissions to prevent duplicate system popups.
     */
    public synchronized void init(final Context context) {
        if (context == null) return;
        this.appContext = context.getApplicationContext();

        // 1. Avoid duplicate initialization if already connected and operational
        if (isInitialized && iminPrintUtils != null && checkPrinterStatus() == 0) {
            Log.i(TAG, "iMin built-in printer already initialized and ready. Skipping redundant init.");
            return;
        }

        // 2. Register USB lifecycle receiver for attached, detached, and permission events
        registerUsbReceiver();

        // 3. Check hardware USB permission on background thread
        printerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    UsbManager usbManager = (UsbManager) appContext.getSystemService(Context.USB_SERVICE);
                    UsbDevice printerDevice = findPrinterUsbDevice(usbManager);

                    if (printerDevice != null) {
                        Log.i(TAG, "Detected USB Printer: " + printerDevice.getProductName() + 
                              " (VID: " + printerDevice.getVendorId() + ", PID: " + printerDevice.getProductId() + ")");

                        if (usbManager.hasPermission(printerDevice)) {
                            Log.i(TAG, "USB permission already granted for " + printerDevice.getProductName() + ". Connecting directly...");
                            connectInternalPrinter();
                            return;
                        }

                        // Permission not yet granted: request it once via PendingIntent
                        if (isPermissionRequested.compareAndSet(false, true)) {
                            Log.i(TAG, "Requesting USB permission for " + printerDevice.getProductName() + "...");
                            Intent intent = new Intent(ACTION_USB_PERMISSION);
                            intent.setPackage(appContext.getPackageName());
                            int flags = (Build.VERSION.SDK_INT >= 31) ? PendingIntent.FLAG_MUTABLE : 0;
                            PendingIntent pi = PendingIntent.getBroadcast(appContext, 0, intent, flags);
                            usbManager.requestPermission(printerDevice, pi);
                        }
                        return;
                    }

                    // Fallback: If device is not enumerated in USB Host list (e.g. managed by system service)
                    connectInternalPrinter();
                } catch (Exception e) {
                    Log.e(TAG, "Error checking USB printer device: " + e.getMessage(), e);
                    connectInternalPrinter();
                }
            }
        });
    }

    /**
     * Finds the thermal printer device in the connected USB device list.
     */
    public UsbDevice findPrinterUsbDevice(UsbManager usbManager) {
        if (usbManager == null) return null;
        try {
            HashMap<String, UsbDevice> deviceList = usbManager.getDeviceList();
            if (deviceList == null || deviceList.isEmpty()) return null;

            for (UsbDevice device : deviceList.values()) {
                int vendorId = device.getVendorId();
                int productId = device.getProductId();
                String name = device.getProductName() != null ? device.getProductName().toLowerCase() : "";

                // Known iMin vendor IDs
                if (vendorId == 1305 || vendorId == 1155 || vendorId == 10473 || 
                    vendorId == 14569 || vendorId == 1504 || vendorId == 44953) {
                    return device;
                }

                // Check device class 7 (Printer)
                if (device.getDeviceClass() == 7) {
                    return device;
                }

                // Check interface class 7
                for (int i = 0; i < device.getInterfaceCount(); i++) {
                    if (device.getInterface(i).getInterfaceClass() == 7) {
                        return device;
                    }
                }

                // Check device product name
                if (name.contains("althico") || name.contains("print") || name.contains("pos")) {
                    return device;
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Registers USB BroadcastReceiver to handle permission results, device connect, and disconnect.
     */
    private synchronized void registerUsbReceiver() {
        if (isReceiverRegistered || appContext == null) return;
        try {
            IntentFilter filter = new IntentFilter();
            filter.addAction(ACTION_USB_PERMISSION);
            filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
            filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);

            usbReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    String action = intent.getAction();
                    if (action == null) return;

                    if (ACTION_USB_PERMISSION.equals(action)) {
                        isPermissionRequested.set(false);
                        synchronized (this) {
                            UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                            boolean granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false);
                            if (granted) {
                                Log.i(TAG, "USB permission GRANTED for " + (device != null ? device.getProductName() : "printer"));
                                printerExecutor.execute(new Runnable() {
                                    @Override
                                    public void run() {
                                        connectInternalPrinter();
                                    }
                                });
                            } else {
                                Log.w(TAG, "USB permission DENIED by user.");
                            }
                        }
                    } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                        UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                        Log.i(TAG, "USB device attached: " + (device != null ? device.getProductName() : "device"));
                        printerExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                UsbManager um = (UsbManager) appContext.getSystemService(Context.USB_SERVICE);
                                UsbDevice pDev = findPrinterUsbDevice(um);
                                if (pDev != null && um.hasPermission(pDev)) {
                                    connectInternalPrinter();
                                }
                            }
                        });
                    } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                        UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                        Log.i(TAG, "USB device detached: " + (device != null ? device.getProductName() : "device"));
                        isInitialized = false;
                    }
                }
            };

            appContext.registerReceiver(usbReceiver, filter);
            isReceiverRegistered = true;
            Log.i(TAG, "USB BroadcastReceiver registered successfully.");
        } catch (Exception e) {
            Log.e(TAG, "Failed to register USB receiver: " + e.getMessage(), e);
        }
    }

    /**
     * Connects to the iMin printer hardware using the official SDK.
     */
    private synchronized void connectInternalPrinter() {
        try {
            Log.i(TAG, "Connecting iMin M2 Max built-in printer via official SDK USB...");
            iminPrintUtils = IminPrintUtils.getInstance(appContext);
            IminPrintUtils.isOpenLog = 1;

            iminPrintUtils.initPrinter(IminPrintUtils.PrintConnectType.USB);
            Thread.sleep(600);

            int status = iminPrintUtils.getPrinterStatus(IminPrintUtils.PrintConnectType.USB);
            Log.i(TAG, "iMin Printer initialized. Status: " + status + " (" + getStatusDescription(status) + ")");
            isInitialized = (status == 0 || status == 8);
            isPermissionRequested.set(false);
        } catch (Exception e) {
            Log.e(TAG, "Error connecting iMin Printer: " + e.getMessage(), e);
            isInitialized = false;
        }
    }

    /**
     * Translates official iMin hardware status codes into human-readable messages.
     */
    public String getStatusDescription(int status) {
        switch (status) {
            case 0:
                return "Printer normal and ready";
            case -1:
                return "Printer not connected or communication error";
            case 1:
                return "Printer not connected";
            case 3:
                return "Print head opened";
            case 7:
                return "Out of paper";
            case 8:
                return "Paper running low";
            default:
                return "Printer status code: " + status;
        }
    }

    /**
     * Checks if the printer hardware is online and ready to print.
     */
    public int checkPrinterStatus() {
        if (iminPrintUtils == null) {
            return -1;
        }
        try {
            return iminPrintUtils.getPrinterStatus(IminPrintUtils.PrintConnectType.USB);
        } catch (Exception e) {
            Log.e(TAG, "Failed to get printer status: " + e.getMessage());
            return -1;
        }
    }

    public boolean isReady() {
        int status = checkPrinterStatus();
        return status == 0;
    }

    /**
     * Prints the required Test Receipt on the iMin M2 Max 58mm printer:
     * SPICE NATION
     * BUILT-IN PRINTER TEST
     * iMin M2 Max
     * 58mm Thermal Printer
     * Printing Successful
     */
    public void printTestReceipt(final PrintCallback callback) {
        printerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                // Prevent duplicate printing
                long now = System.currentTimeMillis();
                if (now - lastPrintTime < DEBOUNCE_TIME_MS || isPrinting.get()) {
                    notifyResult(callback, false, -2, "Print command ignored: previous job in progress.");
                    return;
                }

                if (!ensureInitialized()) {
                    notifyResult(callback, false, -1, "Printer SDK is not initialized. Please wait.");
                    return;
                }

                int status = checkPrinterStatus();
                if (status != 0) {
                    String desc = getStatusDescription(status);
                    Log.w(TAG, "Cannot print test receipt: " + desc);
                    notifyResult(callback, false, status, "Printer not ready: " + desc);
                    return;
                }

                try {
                    isPrinting.set(true);
                    lastPrintTime = System.currentTimeMillis();
                    Log.i(TAG, "Printing Test Receipt on iMin M2 Max 58mm printer...");

                    // 1. Center header
                    iminPrintUtils.setAlignment(1);
                    iminPrintUtils.setTextSize(34);
                    iminPrintUtils.setTextStyle(Typeface.BOLD);
                    iminPrintUtils.printText("SPICE NATION\n");

                    // 2. Subheader
                    iminPrintUtils.setTextSize(26);
                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    iminPrintUtils.printText("BUILT-IN PRINTER TEST\n");
                    iminPrintUtils.printText("--------------------------------\n");

                    // 3. Body
                    iminPrintUtils.setAlignment(1);
                    iminPrintUtils.setTextSize(24);
                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    iminPrintUtils.printText("iMin M2 Max\n");
                    iminPrintUtils.printText("58mm Thermal Printer\n");
                    iminPrintUtils.printText("--------------------------------\n");

                    // 4. Result
                    iminPrintUtils.setTextSize(26);
                    iminPrintUtils.setTextStyle(Typeface.BOLD);
                    iminPrintUtils.printText("Printing Successful\n\n");

                    // 5. Paper feed (M2 Max has manual tear bar)
                    iminPrintUtils.printAndFeedPaper(70);

                    Log.i(TAG, "Test receipt printed successfully.");
                    notifyResult(callback, true, 0, "Test Receipt printed successfully.");
                } catch (Exception e) {
                    Log.e(TAG, "Error printing test receipt: " + e.getMessage(), e);
                    notifyResult(callback, false, -1, "Printing failed: " + e.getMessage());
                } finally {
                    isPrinting.set(false);
                }
            }
        });
    }

    /**
     * Prints a Kitchen Order Ticket (KOT) using real order data.
     */
    public void printKot(final JSONObject orderData, final PrintCallback callback) {
        printerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (!ensureInitialized()) {
                    notifyResult(callback, false, -1, "Printer SDK is not initialized.");
                    return;
                }

                int status = checkPrinterStatus();
                if (status != 0) {
                    String desc = getStatusDescription(status);
                    notifyResult(callback, false, status, "Printer not ready: " + desc);
                    return;
                }

                try {
                    isPrinting.set(true);
                    lastPrintTime = System.currentTimeMillis();

                    String tableNo = orderData.optString("tableNumber", orderData.optString("tableName", ""));
                    if (tableNo.isEmpty()) tableNo = "Dine-In";
                    String orderId = orderData.optString("orderId", orderData.optString("id", "KOT-1"));
                    String orderType = orderData.optString("orderType", "DINE_IN");
                    String waiter = orderData.optString("waiterName", orderData.optString("server", ""));
                    String timestamp = orderData.optString("createdAt", orderData.optString("time", ""));
                    JSONArray items = orderData.optJSONArray("items");

                    Log.i(TAG, "Printing KOT for order #" + orderId + ", Table: " + tableNo);

                    // Header
                    iminPrintUtils.setAlignment(1);
                    iminPrintUtils.setTextSize(32);
                    iminPrintUtils.setTextStyle(Typeface.BOLD);
                    iminPrintUtils.printText("** KOT **\n");

                    iminPrintUtils.setTextSize(24);
                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    iminPrintUtils.printText("Order: #" + orderId + "  |  " + orderType + "\n");
                    iminPrintUtils.printText("Table: " + tableNo + (waiter.isEmpty() ? "" : "  |  " + waiter) + "\n");
                    if (!timestamp.isEmpty()) {
                        iminPrintUtils.printText("Time: " + timestamp + "\n");
                    }
                    iminPrintUtils.printText("--------------------------------\n");

                    // Items list
                    iminPrintUtils.setAlignment(0);
                    iminPrintUtils.setTextSize(24);
                    if (items != null && items.length() > 0) {
                        for (int i = 0; i < items.length(); i++) {
                            JSONObject item = items.getJSONObject(i);
                            String name = item.optString("name", item.optString("dishName", item.optString("title", "Item")));
                            int qty = item.optInt("quantity", item.optInt("qty", 1));
                            String notes = item.optString("notes", item.optString("instruction", ""));

                            iminPrintUtils.setTextStyle(Typeface.BOLD);
                            iminPrintUtils.printText(qty + "x " + name + "\n");
                            if (!notes.isEmpty()) {
                                iminPrintUtils.setTextStyle(Typeface.NORMAL);
                                iminPrintUtils.printText("   * Note: " + notes + "\n");
                            }
                        }
                    } else {
                        iminPrintUtils.printText("1x Order Items\n");
                    }

                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    iminPrintUtils.printText("--------------------------------\n\n");
                    // Feed paper past the M2 Max manual tear bar
                    iminPrintUtils.printAndFeedPaper(100);

                    // Allow hardware to settle before any next job
                    try { Thread.sleep(400); } catch (InterruptedException ignored) {}

                    Log.i(TAG, "KOT #" + orderId + " printed successfully.");
                    notifyResult(callback, true, 0, "KOT printed successfully.");
                } catch (Exception e) {
                    Log.e(TAG, "Error printing KOT: " + e.getMessage(), e);
                    notifyResult(callback, false, -1, "KOT printing failed: " + e.getMessage());
                } finally {
                    isPrinting.set(false);
                }
            }
        });
    }

    /**
     * Prints a Customer Bill using real bill/order data.
     */
    public void printCustomerBill(final JSONObject billData, final PrintCallback callback) {
        printerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (!ensureInitialized()) {
                    notifyResult(callback, false, -1, "Printer SDK is not initialized.");
                    return;
                }

                int status = checkPrinterStatus();
                if (status != 0) {
                    String desc = getStatusDescription(status);
                    notifyResult(callback, false, status, "Printer not ready: " + desc);
                    return;
                }

                try {
                    isPrinting.set(true);
                    lastPrintTime = System.currentTimeMillis();

                    String storeName = billData.optString("storeName", "SPICE NATION");
                    String address = billData.optString("address", "");
                    String phone = billData.optString("phone", "");
                    String gstNumber = billData.optString("gstNumber", "");
                    String billNo = billData.optString("billNo", billData.optString("billNumber", billData.optString("orderId", "1")));
                    String dateTime = billData.optString("dateTime", "");
                    String tableNo = billData.optString("tableName", billData.optString("tableNumber", ""));
                    
                    // Always use Rs. as currency to avoid unsupported unicode symbol glitch
                    String currency = "Rs. ";
                    
                    JSONArray items = billData.optJSONArray("items");

                    // Calculate items and subtotal
                    double calculatedSubtotal = 0.0;
                    if (items != null && items.length() > 0) {
                        for (int i = 0; i < items.length(); i++) {
                            JSONObject item = items.getJSONObject(i);
                            int qty = item.optInt("quantity", item.optInt("qty", 1));
                            if (qty <= 0) qty = 1;
                            double unitPrice = item.optDouble("unitPrice", item.optDouble("price", 0.0));
                            double lineTotal = 0.0;
                            if (item.has("lineTotal")) {
                                lineTotal = item.optDouble("lineTotal", 0.0);
                            } else if (item.has("total")) {
                                lineTotal = item.optDouble("total", 0.0);
                            } else if (unitPrice > 0.0) {
                                lineTotal = unitPrice * qty;
                            }
                            calculatedSubtotal += lineTotal;
                        }
                    }

                    double subtotal = billData.optDouble("subtotal", calculatedSubtotal);
                    if (subtotal <= 0.0) subtotal = calculatedSubtotal;

                    double discount = billData.optDouble("discount", 0.0);
                    double discountRate = billData.optDouble("discountRate", 0.0);
                    double baseForTax = (discount > 0.0) ? (subtotal - discount) : subtotal;

                    double taxRate = billData.optDouble("taxRate", 5.0);
                    double tax = billData.optDouble("tax", 0.0);
                    if (tax <= 0.0 && taxRate > 0.0 && baseForTax > 0.0) {
                        tax = baseForTax * (taxRate / 100.0);
                    }

                    double total = billData.optDouble("total", 0.0);
                    if (total <= 0.0) {
                        total = baseForTax + tax;
                    }

                    String footerMsg = billData.optString("footer", "Thank you for dining with us!");

                    Log.i(TAG, "Printing Customer Bill #" + billNo + " - Subtotal: " + subtotal + ", Tax: " + tax + ", Total: " + total);

                    // 1. Header (Store details)
                    iminPrintUtils.setAlignment(1);
                    iminPrintUtils.setTextSize(30);
                    iminPrintUtils.setTextStyle(Typeface.BOLD);
                    iminPrintUtils.printText(storeName.toUpperCase() + "\n");

                    iminPrintUtils.setTextSize(22);
                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    if (!address.isEmpty()) iminPrintUtils.printText(address + "\n");
                    if (!phone.isEmpty()) iminPrintUtils.printText("Ph: " + phone + "\n");
                    if (!gstNumber.isEmpty()) iminPrintUtils.printText("GSTIN: " + gstNumber + "\n");
                    iminPrintUtils.printText("--------------------------------\n");

                    // 2. Bill & Table info
                    iminPrintUtils.setAlignment(0);
                    iminPrintUtils.setTextSize(22);
                    iminPrintUtils.printText("Bill: #" + billNo + (tableNo.isEmpty() ? "" : "  |  " + tableNo) + "\n");
                    if (!dateTime.isEmpty()) iminPrintUtils.printText("Date: " + dateTime + "\n");
                    iminPrintUtils.printText("--------------------------------\n");

                    // 3. Items header
                    iminPrintUtils.setTextStyle(Typeface.BOLD);
                    printTwoColumns("ITEM", "AMOUNT(Rs.)", 32);
                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    iminPrintUtils.printText("--------------------------------\n");

                    // 4. Item lines
                    iminPrintUtils.setTextSize(23);
                    if (items != null && items.length() > 0) {
                        for (int i = 0; i < items.length(); i++) {
                            JSONObject item = items.getJSONObject(i);
                            String name = item.optString("name", item.optString("dishName", item.optString("title", "Item")));
                            int qty = item.optInt("quantity", item.optInt("qty", 1));
                            if (qty <= 0) qty = 1;

                            double unitPrice = item.optDouble("unitPrice", item.optDouble("price", 0.0));
                            double lineTotal = 0.0;
                            if (item.has("lineTotal")) {
                                lineTotal = item.optDouble("lineTotal", 0.0);
                            } else if (item.has("total")) {
                                lineTotal = item.optDouble("total", 0.0);
                            } else if (unitPrice > 0.0) {
                                lineTotal = unitPrice * qty;
                            }

                            if (unitPrice <= 0.0 && lineTotal > 0.0) {
                                unitPrice = lineTotal / qty;
                            }

                            String left = qty + "x " + name;
                            String right = String.format(Locale.US, "%.2f", lineTotal);
                            printTwoColumns(left, right, 32);

                            if (qty > 1 && unitPrice > 0.0) {
                                iminPrintUtils.setTextSize(19);
                                iminPrintUtils.printText("   (" + qty + " @ " + String.format(Locale.US, "%.2f", unitPrice) + " each)\n");
                                iminPrintUtils.setTextSize(23);
                            }
                        }
                    }
                    iminPrintUtils.setTextSize(22);
                    iminPrintUtils.printText("--------------------------------\n");

                    // 5. Financial Summary (Subtotal, Tax, Total)
                    printTwoColumns("Subtotal:", currency + String.format(Locale.US, "%.2f", subtotal), 32);
                    if (discount > 0.0) {
                        String discLabel = discountRate > 0 
                            ? String.format(Locale.US, "Discount (%.0f%%):", discountRate) 
                            : "Discount:";
                        printTwoColumns(discLabel, "-" + currency + String.format(Locale.US, "%.2f", discount), 32);
                    }
                    
                    double cgstRate = billData.optDouble("cgstRate", -1.0);
                    double sgstRate = billData.optDouble("sgstRate", -1.0);
                    double cgst = billData.optDouble("cgst", 0.0);
                    double sgst = billData.optDouble("sgst", 0.0);

                    if (cgstRate >= 0.0 || sgstRate >= 0.0 || cgst > 0.0 || sgst > 0.0) {
                        double actualCgstRate = (cgstRate >= 0.0) ? cgstRate : (taxRate / 2.0);
                        double actualSgstRate = (sgstRate >= 0.0) ? sgstRate : (taxRate / 2.0);
                        if (cgst <= 0.0 && actualCgstRate > 0.0 && baseForTax > 0.0) {
                            cgst = baseForTax * (actualCgstRate / 100.0);
                        }
                        if (sgst <= 0.0 && actualSgstRate > 0.0 && baseForTax > 0.0) {
                            sgst = baseForTax * (actualSgstRate / 100.0);
                        }
                        printTwoColumns(String.format(Locale.US, "CGST (%.1f%%):", actualCgstRate), currency + String.format(Locale.US, "%.2f", cgst), 32);
                        printTwoColumns(String.format(Locale.US, "SGST (%.1f%%):", actualSgstRate), currency + String.format(Locale.US, "%.2f", sgst), 32);
                    } else {
                        String taxLabel = String.format(Locale.US, "Tax (%.1f%%):", taxRate);
                        printTwoColumns(taxLabel, currency + String.format(Locale.US, "%.2f", tax), 32);
                    }
                    iminPrintUtils.printText("--------------------------------\n");

                    // 6. Grand Total (Centered prominent section)
                    iminPrintUtils.setAlignment(1);
                    iminPrintUtils.setTextSize(22);
                    iminPrintUtils.setTextStyle(Typeface.BOLD);
                    iminPrintUtils.printText("TOTAL AMOUNT\n");
                    iminPrintUtils.setTextSize(32);
                    iminPrintUtils.printText(currency + String.format(Locale.US, "%.2f", total) + "\n");

                    iminPrintUtils.setTextSize(22);
                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    iminPrintUtils.printText("--------------------------------\n");

                    // 7. Footer (Centered)
                    iminPrintUtils.setAlignment(1);
                    iminPrintUtils.setTextStyle(Typeface.BOLD);
                    iminPrintUtils.printText(footerMsg + "\n");
                    iminPrintUtils.setTextSize(20);
                    iminPrintUtils.setTextStyle(Typeface.NORMAL);
                    iminPrintUtils.printText("Powered by BilliPoP\n\n");

                    // Feed paper past tear bar
                    iminPrintUtils.printAndFeedPaper(100);

                    // Allow hardware to settle
                    try { Thread.sleep(400); } catch (InterruptedException ignored) {}

                    Log.i(TAG, "Bill #" + billNo + " printed successfully.");
                    notifyResult(callback, true, 0, "Bill printed successfully.");
                } catch (Exception e) {
                    Log.e(TAG, "Error printing Bill: " + e.getMessage(), e);
                    notifyResult(callback, false, -1, "Bill printing failed: " + e.getMessage());
                } finally {
                    isPrinting.set(false);
                }
            }
        });
    }

    /**
     * Alias for printKot
     */
    public void printKOT(final JSONObject orderData, final PrintCallback callback) {
        printKot(orderData, callback);
    }

    /**
     * Alias for printCustomerBill
     */
    public void printBill(final JSONObject billData, final PrintCallback callback) {
        printCustomerBill(billData, callback);
    }

    /**
     * Sends raw ESC/POS command bytes directly to the iMin physical hardware.
     */
    public void printRawEscPos(final byte[] data, final PrintCallback callback) {
        if (data == null || data.length == 0) return;

        printerExecutor.execute(new Runnable() {
            @Override
            public void run() {
                if (!ensureInitialized()) {
                    notifyResult(callback, false, -1, "Printer SDK is not initialized.");
                    return;
                }

                int status = checkPrinterStatus();
                if (status != 0) {
                    notifyResult(callback, false, status, "Printer not ready: " + getStatusDescription(status));
                    return;
                }

                try {
                    isPrinting.set(true);
                    byte[] cleanData = sanitizeRupeeBytes(data);
                    iminPrintUtils.sendRAWData(cleanData);
                    iminPrintUtils.printAndFeedPaper(80);
                    notifyResult(callback, true, 0, "ESC/POS payload printed.");
                } catch (Exception e) {
                    Log.e(TAG, "Error sending raw ESC/POS: " + e.getMessage(), e);
                    notifyResult(callback, false, -1, e.getMessage());
                } finally {
                    isPrinting.set(false);
                }
            }
        });
    }

    private byte[] sanitizeRupeeBytes(byte[] data) {
        try {
            String text = new String(data, StandardCharsets.UTF_8);
            if (text.contains("₹")) {
                text = text.replace("₹", "Rs. ");
                return text.getBytes(StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}
        return data;
    }

    private void printTwoColumns(String left, String right, int totalChars) {
        if (left == null) left = "";
        if (right == null) right = "";
        int leftLen = left.length();
        int rightLen = right.length();

        if (leftLen + rightLen >= totalChars) {
            // Print left line, and right-align amount on next line
            iminPrintUtils.printText(left + "\n");
            int spaces = totalChars - rightLen;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.max(0, spaces); i++) {
                sb.append(" ");
            }
            sb.append(right).append("\n");
            iminPrintUtils.printText(sb.toString());
        } else {
            int spaces = totalChars - leftLen - rightLen;
            StringBuilder sb = new StringBuilder(left);
            for (int i = 0; i < spaces; i++) {
                sb.append(" ");
            }
            sb.append(right).append("\n");
            iminPrintUtils.printText(sb.toString());
        }
    }

    private boolean ensureInitialized() {
        if (iminPrintUtils == null) {
            if (appContext != null) {
                init(appContext);
                try { Thread.sleep(600); } catch (Exception ignored) {}
            }
        }
        return iminPrintUtils != null;
    }

    private void notifyResult(final PrintCallback callback, final boolean success, final int status, final String message) {
        if (callback != null) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    callback.onResult(success, status, message);
                }
            });
        }
    }

    public void destroy() {
        try {
            if (iminPrintUtils != null) {
                iminPrintUtils.disConnectDevices();
            }
        } catch (Exception ignored) {}
    }
}
