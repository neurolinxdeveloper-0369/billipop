package com.rollintechno.billipop;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import com.getcapacitor.BridgeActivity;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView.setWebContentsDebuggingEnabled(true);

        try {
            // Initialize official iMin M2 Max 58mm printer hardware manager
            IminPrinterManager.getInstance().init(this);
        } catch (Exception e) {
            e.printStackTrace();
        }

        try {
            getBridge().getWebView().addJavascriptInterface(new BilliPoPPrinterBridge(), "BilliPoPPrinter");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }

    public class BilliPoPPrinterBridge {
        private BluetoothSocket currentBtSocket = null;
        private static final String SPP_UUID_STR = "00001101-0000-1000-8000-00805F9B34FB";

        @JavascriptInterface
        public void printHtml(final String htmlContent) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        WebView printWebView = new WebView(MainActivity.this);
                        printWebView.setWebViewClient(new WebViewClient() {
                            @Override
                            public void onPageFinished(WebView view, String url) {
                                try {
                                    PrintManager printManager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                                    if (printManager != null) {
                                        PrintDocumentAdapter printAdapter = view.createPrintDocumentAdapter("BilliPoP_Receipt");
                                        printManager.print("BilliPoP_Receipt", printAdapter, new PrintAttributes.Builder().build());
                                    }
                                } catch (Exception err) {
                                    err.printStackTrace();
                                }
                            }
                        });
                        printWebView.loadDataWithBaseURL("https://localhost/", htmlContent, "text/html", "UTF-8", null);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            });
        }

        @JavascriptInterface
        public String printTestReceipt() {
            final JSONObject result = new JSONObject();
            final CountDownLatch latch = new CountDownLatch(1);
            IminPrinterManager.getInstance().printTestReceipt(new IminPrinterManager.PrintCallback() {
                @Override
                public void onResult(boolean success, int status, String message) {
                    try {
                        result.put("success", success);
                        result.put("status", status);
                        result.put("message", message);
                    } catch (Exception ignored) {}
                    latch.countDown();
                }
            });
            try {
                latch.await(4000, TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {}
            return result.toString();
        }

        @JavascriptInterface
        public String printKot(final String orderJson) {
            final JSONObject result = new JSONObject();
            final CountDownLatch latch = new CountDownLatch(1);
            try {
                JSONObject json = new JSONObject(orderJson != null ? orderJson : "{}");
                IminPrinterManager.getInstance().printKot(json, new IminPrinterManager.PrintCallback() {
                    @Override
                    public void onResult(boolean success, int status, String message) {
                        try {
                            result.put("success", success);
                            result.put("status", status);
                            result.put("message", message);
                        } catch (Exception ignored) {}
                        latch.countDown();
                    }
                });
                latch.await(4000, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                try {
                    result.put("success", false);
                    result.put("status", -1);
                    result.put("message", e.getMessage());
                } catch (Exception ignored) {}
            }
            return result.toString();
        }

        @JavascriptInterface
        public String printCustomerBill(final String billJson) {
            final JSONObject result = new JSONObject();
            final CountDownLatch latch = new CountDownLatch(1);
            try {
                JSONObject json = new JSONObject(billJson != null ? billJson : "{}");
                IminPrinterManager.getInstance().printCustomerBill(json, new IminPrinterManager.PrintCallback() {
                    @Override
                    public void onResult(boolean success, int status, String message) {
                        try {
                            result.put("success", success);
                            result.put("status", status);
                            result.put("message", message);
                        } catch (Exception ignored) {}
                        latch.countDown();
                    }
                });
                latch.await(4000, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                try {
                    result.put("success", false);
                    result.put("status", -1);
                    result.put("message", e.getMessage());
                } catch (Exception ignored) {}
            }
            return result.toString();
        }

        @JavascriptInterface
        public String printKOT(final String orderJson) {
            return printKot(orderJson);
        }

        @JavascriptInterface
        public String printBill(final String billJson) {
            return printCustomerBill(billJson);
        }

        @JavascriptInterface
        public String getPrinterStatus() {
            int status = IminPrinterManager.getInstance().checkPrinterStatus();
            String desc = IminPrinterManager.getInstance().getStatusDescription(status);
            JSONObject obj = new JSONObject();
            try {
                obj.put("status", status);
                obj.put("description", desc);
                obj.put("ready", status == 0);
            } catch (Exception ignored) {}
            return obj.toString();
        }

        @JavascriptInterface
        public boolean printRawEscPos(final String base64Payload) {
            try {
                byte[] data = Base64.decode(base64Payload, Base64.DEFAULT);
                CountDownLatch latch = new CountDownLatch(1);
                java.util.concurrent.atomic.AtomicBoolean accepted = new java.util.concurrent.atomic.AtomicBoolean(false);
                IminPrinterManager.getInstance().printRawEscPos(data, (success, status, message) -> {
                    accepted.set(success);
                    latch.countDown();
                });
                return latch.await(4000, TimeUnit.MILLISECONDS) && accepted.get();
            } catch (Exception e) {
                e.printStackTrace();
                return false;
            }
        }

        @JavascriptInterface
        public String getPairedBluetoothDevices() {
            try {
                BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (adapter == null || !adapter.isEnabled()) {
                    return "[]";
                }
                Set<BluetoothDevice> devices = adapter.getBondedDevices();
                JSONArray arr = new JSONArray();
                if (devices != null) {
                    for (BluetoothDevice dev : devices) {
                        JSONObject obj = new JSONObject();
                        obj.put("name", dev.getName() != null ? dev.getName() : "Bluetooth Printer");
                        obj.put("address", dev.getAddress());
                        arr.put(obj);
                    }
                }
                return arr.toString();
            } catch (Exception e) {
                return "[]";
            }
        }

        @JavascriptInterface
        public boolean connectBluetooth(final String macAddress) {
            try {
                if (currentBtSocket != null) {
                    try { currentBtSocket.close(); } catch (Exception ignored) {}
                    currentBtSocket = null;
                }
                BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
                if (adapter == null) return false;
                BluetoothDevice dev = adapter.getRemoteDevice(macAddress);
                adapter.cancelDiscovery();

                // Method A: Standard SPP RFCOMM
                try {
                    UUID sppUuid = UUID.fromString(SPP_UUID_STR);
                    currentBtSocket = dev.createRfcommSocketToServiceRecord(sppUuid);
                    currentBtSocket.connect();
                    return true;
                } catch (Exception e1) {
                    // Method B: Hidden RFCOMM channel 1 fallback for POS thermal printers
                    try {
                        java.lang.reflect.Method m = dev.getClass().getMethod("createRfcommSocket", new Class[]{int.class});
                        currentBtSocket = (BluetoothSocket) m.invoke(dev, 1);
                        if (currentBtSocket != null) {
                            currentBtSocket.connect();
                            return true;
                        }
                    } catch (Exception e2) {
                        e2.printStackTrace();
                    }
                }
                return false;
            } catch (Exception e) {
                e.printStackTrace();
                return false;
            }
        }

        @JavascriptInterface
        public boolean isIminOrPosDevice() {
            String mfg = android.os.Build.MANUFACTURER != null ? android.os.Build.MANUFACTURER.toLowerCase() : "";
            String model = android.os.Build.MODEL != null ? android.os.Build.MODEL.toLowerCase() : "";
            return mfg.contains("imin") || model.contains("imin") || model.contains("m2") || mfg.contains("sunmi") || model.contains("pos");
        }

        @JavascriptInterface
        public boolean isAvailable() {
            return true;
        }
    }
}
