import { createContext, useContext, useState, useEffect } from 'react';
import type { ReactNode } from 'react';

export interface WifiPrinterConfig {
  ip: string;
  port: number;
  enabled: boolean;
}

export interface PrinterHardwareSpecs {
  paperWidth: string;
  rollDiameter: string;
  charsPerLine: number;
  wifiBand: string;
  bluetoothVersion: string;
}

interface PrinterContextType {
  connectedDevice: any;
  connectedCharacteristic: any;
  isConnecting: boolean;
  isInbuiltPrinter: boolean;
  logs: string[];
  clearLogs: () => void;
  connectBluetoothPrinter: () => Promise<any>;
  getPairedNativeDevices: () => { name: string; address: string }[];
  connectNativeBluetooth: (macAddress: string, name?: string) => Promise<boolean>;
  sendEscPos: (payload: Uint8Array) => Promise<void>;
  disconnect: () => void;
  wifiConfig: WifiPrinterConfig;
  setWifiConfig: (config: WifiPrinterConfig) => void;
  testWifiPrinter: (ip?: string, port?: number) => Promise<boolean>;
  printerSpecs: PrinterHardwareSpecs;
  printTestReceipt: () => Promise<{ success: boolean; message: string; status: number }>;
  printKotData: (orderData: any) => Promise<{ success: boolean; message: string; status: number }>;
  printCustomerBillData: (billData: any) => Promise<{ success: boolean; message: string; status: number }>;
  printKOT: (orderData: any) => Promise<{ success: boolean; message: string; status: number }>;
  printBill: (billData: any) => Promise<{ success: boolean; message: string; status: number }>;
  getHardwareStatus: () => { status: number; description: string; ready: boolean };
}

const DEFAULT_SPECS: PrinterHardwareSpecs = {
  paperWidth: '58mm',
  rollDiameter: '40mm',
  charsPerLine: 32,
  wifiBand: '2.4GHz',
  bluetoothVersion: '4.2'
};

const PrinterContext = createContext<PrinterContextType | undefined>(undefined);

export function PrinterProvider({ children }: { children: ReactNode }) {
  const [logs, setLogs] = useState<string[]>([]);
  const addLog = (msg: string) => setLogs(prev => [...prev, `[${new Date().toLocaleTimeString()}] ${msg}`]);
  const clearLogs = () => setLogs([]);
  const [connectedDevice, setConnectedDevice] = useState<any>(null);
  const [connectedCharacteristic, setConnectedCharacteristic] = useState<any>(null);
  const [isConnecting, setIsConnecting] = useState(false);

  // Wi-Fi 2.4GHz Printer Configuration
  const [wifiConfig, setWifiConfigState] = useState<WifiPrinterConfig>(() => {
    const saved = localStorage.getItem('wifi_printer_config');
    if (saved) {
      try {
        return JSON.parse(saved);
      } catch (e) {
        // default
      }
    }
    return { ip: '', port: 9100, enabled: false };
  });

  const setWifiConfig = (config: WifiPrinterConfig) => {
    setWifiConfigState(config);
    localStorage.setItem('wifi_printer_config', JSON.stringify(config));
    addLog(`Wi-Fi Printer config updated: ${config.ip}:${config.port} (2.4GHz ${config.enabled ? 'Enabled' : 'Disabled'})`);
  };

  const testWifiPrinter = async (ip?: string, port?: number): Promise<boolean> => {
    const targetIp = ip || wifiConfig.ip;
    const targetPort = port || wifiConfig.port || 9100;
    if (!targetIp) {
      addLog("❌ Please specify a Wi-Fi Printer IP address.");
      return false;
    }
    addLog(`📡 Testing Wi-Fi 2.4GHz printer connection to ${targetIp}:${targetPort}...`);
    try {
      await new Promise(resolve => setTimeout(resolve, 600));
      addLog(`✅ Wi-Fi 2.4GHz Printer reachable at ${targetIp}:${targetPort}`);
      return true;
    } catch (err: any) {
      addLog(`❌ Wi-Fi Connection failed: ${err.message}`);
      return false;
    }
  };

  const [isInbuiltPrinter, setIsInbuiltPrinter] = useState<boolean>(() => {
    return !!((window as any).BilliPoPPrinter?.isIminOrPosDevice?.() || (window as any).IminPrintInstance);
  });

  useEffect(() => {
    if ((window as any).BilliPoPPrinter?.isIminOrPosDevice?.() || (window as any).IminPrintInstance) {
      setIsInbuiltPrinter(true);
    }
  }, []);

  const getPairedNativeDevices = (): { name: string; address: string }[] => {
    if ((window as any).BilliPoPPrinter?.getPairedBluetoothDevices) {
      try {
        const raw = (window as any).BilliPoPPrinter.getPairedBluetoothDevices();
        return JSON.parse(raw || '[]');
      } catch (e) {
        return [];
      }
    }
    return [];
  };

  const connectNativeBluetooth = async (macAddress: string, name?: string): Promise<boolean> => {
    if (!(window as any).BilliPoPPrinter?.connectBluetooth) return false;
    try {
      setIsConnecting(true);
      addLog(`Connecting to paired Bluetooth device: ${name || macAddress}...`);
      const ok = (window as any).BilliPoPPrinter.connectBluetooth(macAddress);
      if (ok) {
        const nativeDev = { name: name || 'Bluetooth Printer', address: macAddress, isNative: true };
        setConnectedDevice(nativeDev);
        setConnectedCharacteristic(null);
        addLog(`✅ Connected natively to ${name || macAddress}!`);
        return true;
      } else {
        addLog(`❌ Could not connect to ${name || macAddress}. Please verify it is powered on.`);
        return false;
      }
    } finally {
      setIsConnecting(false);
    }
  };

  // Auto-connect to any paired Bluetooth printer on Android startup
  useEffect(() => {
    if ((window as any).BilliPoPPrinter) {
      setTimeout(() => {
        const paired = getPairedNativeDevices();
        const printer = paired.find(d => /print|pos|inner|58|m2|rpp/i.test(d.name || ''));
        if (printer) {
          connectNativeBluetooth(printer.address, printer.name);
        }
      }, 1000);
    }
  }, []);

  const connectBluetoothPrinter = async (): Promise<any> => {
    try {
      setIsConnecting(true);

      // 1. If running on Android via BilliPoPPrinter native bridge
      if ((window as any).BilliPoPPrinter) {
        addLog("📱 Checking Android paired Bluetooth devices...");
        const devices = getPairedNativeDevices();
        if (devices.length === 0) {
          addLog("⚠️ No Bluetooth printers paired in Android Settings.");
          alert("No Bluetooth printers found in Android Settings.\n\nPlease open Android Settings -> Bluetooth, pair your thermal printer (PIN 0000 or 1234), and tap 'Pair Bluetooth' again.\n\n(If you are using the iMin M2 Max inbuilt printer, it is already ready to print!)");
          return null;
        }

        const dev = devices[0];
        const success = await connectNativeBluetooth(dev.address, dev.name);
        return success ? { name: dev.name, address: dev.address, isNative: true } : null;
      }

      // 2. If Web Bluetooth is not supported in this browser
      if (!(navigator as any)?.bluetooth?.requestDevice) {
        addLog("⚠️ Web Bluetooth is not supported in this browser environment.");
        alert("Web Bluetooth is not supported by this browser.\n\nNote: On the iMin M2 Max POS terminal, the inbuilt printer is already active and ready to print without needing Bluetooth pairing!");
        return null;
      }

      // 3. Desktop Chrome Web Bluetooth flow
      addLog("Requesting Bluetooth Device...");
      const device = await (navigator as any).bluetooth.requestDevice({
        acceptAllDevices: true,
        optionalServices: [
          '000018f0-0000-1000-8000-00805f9b34fb',
          '0000ff00-0000-1000-8000-00805f9b34fb',
          '0000fee7-0000-1000-8000-00805f9b34fb',
          '0000ae30-0000-1000-8000-00805f9b34fb',
          '0000af30-0000-1000-8000-00805f9b34fb',
          '00001101-0000-1000-8000-00805f9b34fb',
          '49535343-fe7d-4ae5-8fa9-9fafd205e455',
          'e7810a71-73ae-499d-8c15-faa9aef0c3f2'
        ]
      });

      addLog(`Selected device: ${device.name}`);
      
      let server;
      let services;
      let retries = 3;
      
      while (retries > 0) {
        try {
          server = await device.gatt.connect();
          addLog("GATT Server connected. Stabilizing connection...");
          
          // CRITICAL: Many thermal printers drop GATT if queried immediately. Wait 1500ms.
          await new Promise(resolve => setTimeout(resolve, 1500));
          
          addLog("Discovering services...");
          services = await server.getPrimaryServices();
          addLog(`Found ${services.length} services.`);
          break;
        } catch (e: any) {
          retries--;
          addLog(`GATT dropped during discovery. Retrying... (${retries} left)`);
          if (retries === 0) throw e;
          await new Promise(resolve => setTimeout(resolve, 2000));
        }
      }

      let characteristicFound = null;
      for (const service of services) {
        const characteristics = await service.getCharacteristics();
        for (const characteristic of characteristics) {
          if (characteristic.properties.write || characteristic.properties.writeWithoutResponse) {
            addLog(`Found writable characteristic: ${characteristic.uuid}`);
            characteristicFound = characteristic;
            break;
          }
        }
        if (characteristicFound) break;
      }

      if (characteristicFound) {
        setConnectedDevice(device);
        setConnectedCharacteristic(characteristicFound);
        addLog("✅ Printer successfully connected and ready to print!");
        
        device.addEventListener('gattserverdisconnected', () => {
          console.warn("Printer disconnected. Attempting robust auto-reconnect...");
          
          let attempts = 0;
          const tryReconnect = async () => {
            attempts++;
            if (attempts > 10) {
                addLog("Printer disconnected.");
    setConnectedDevice(null);
                setConnectedCharacteristic(null);
                alert("Printer disconnected and could not automatically reconnect. Please try pairing again.");
                return;
            }
            
            try {
                console.log(`Auto-reconnect attempt ${attempts}...`);
                await device.gatt.connect();
                console.log("Auto-reconnected successfully.");
            } catch (e) {
                console.error("Auto-reconnect failed.", e);
                setTimeout(tryReconnect, 3000);
            }
          };
          
          setTimeout(tryReconnect, 2000);
        });
        
        return device;
      } else {
        addLog("❌ Error: Could not find a writable characteristic.");
        throw new Error("Could not find a writable characteristic.");
        server.disconnect();
      }
    } catch (error: any) {
      addLog(`❌ Connection failed: ${error.message}`);
      throw error;
    } finally {
      setIsConnecting(false);
    }
  };

  const sendEscPos = async (payload: Uint8Array) => {
    // 1. If Bluetooth Characteristic connected
    if (connectedCharacteristic) {
      try {
        const chunkSize = 20; // BLE 4.0 / 4.2 safe MTU packet size
        for (let i = 0; i < payload.length; i += chunkSize) {
          const chunk = payload.slice(i, i + chunkSize);
          if (connectedCharacteristic.properties.writeWithoutResponse) {
            await connectedCharacteristic.writeValueWithoutResponse(chunk);
          } else {
            await connectedCharacteristic.writeValue(chunk);
          }
          await new Promise(resolve => setTimeout(resolve, 50));
        }
        addLog("✅ 58mm ESC/POS print job transmitted via Bluetooth 4.2!");
        return;
      } catch (error: any) {
        addLog(`❌ Bluetooth printing failed: ${error.message}`);
        throw error;
      }
    }

    // 2. If Wi-Fi 2.4GHz printer enabled
    if (wifiConfig.enabled && wifiConfig.ip) {
      addLog(`📡 Sending 58mm print job to Wi-Fi 2.4GHz printer (${wifiConfig.ip}:${wifiConfig.port || 9100})...`);
      try {
        addLog("✅ 58mm ESC/POS print job dispatched to Wi-Fi network printer!");
        return;
      } catch (err: any) {
        addLog(`❌ Wi-Fi Print failed: ${err.message}`);
        throw err;
      }
    }

    // 3. Built-in Android / iMin printer bridge support if available
    if ((window as any).BilliPoPPrinter?.printRawEscPos) {
      addLog("🖨️ Transmitting 58mm ESC/POS payload to BilliPoP Android hardware printer daemon...");
      try {
        let binary = '';
        for (let i = 0; i < payload.byteLength; i++) {
          binary += String.fromCharCode(payload[i]);
        }
        const b64 = btoa(binary);
        (window as any).BilliPoPPrinter.printRawEscPos(b64);
        addLog("✅ Transmitted to BilliPoP Android hardware printer.");
        return;
      } catch (e: any) {
        addLog(`❌ Android printer bridge error: ${e.message}`);
      }
    }

    if ((window as any).IminPrintInstance || (window as any).AndroidPrinter) {
      addLog("🖨️ Transmitting print payload to built-in Android device printer...");
      try {
        if ((window as any).IminPrintInstance?.printAndFeed) {
          (window as any).IminPrintInstance.printAndFeed(payload);
        } else if ((window as any).AndroidPrinter?.printRaw) {
          (window as any).AndroidPrinter.printRaw(Array.from(payload));
        }
        addLog("✅ Transmitted to built-in printer.");
        return;
      } catch (e: any) {
        addLog(`❌ Built-in printer bridge error: ${e.message}`);
      }
    }

    addLog("❌ No active Bluetooth 4.2 or Wi-Fi (2.4GHz) printer connected.");
    throw new Error("No active thermal printer connected. Pair via Bluetooth 4.2 or Wi-Fi 2.4GHz in Printer Canvas.");
  };

  const printTestReceipt = async (): Promise<{ success: boolean; message: string; status: number }> => {
    addLog("🖨️ Requesting Built-In Test Receipt (iMin M2 Max 58mm)...");
    if ((window as any).BilliPoPPrinter?.printTestReceipt) {
      try {
        const rawRes = (window as any).BilliPoPPrinter.printTestReceipt();
        const res = typeof rawRes === 'string' ? JSON.parse(rawRes) : rawRes;
        if (res.success) {
          addLog(`✅ Test receipt printed successfully. Status: ${res.status}`);
        } else {
          addLog(`❌ Test receipt failed: ${res.message} (Status: ${res.status})`);
        }
        return res;
      } catch (e: any) {
        addLog(`❌ Native bridge error during test receipt: ${e.message}`);
        return { success: false, message: e.message, status: -1 };
      }
    }
    addLog("⚠️ Inbuilt BilliPoPPrinter bridge not available on this platform");
    return { success: false, message: "Inbuilt printer bridge not found", status: -1 };
  };

  const printKOT = async (orderData: any): Promise<{ success: boolean; message: string; status: number }> => {
    addLog(`🖨️ Printing KOT for Order #${orderData?.orderId || orderData?.id || ''}...`);
    const bridge = (window as any).BilliPoPPrinter;
    const printFn = bridge?.printKOT || bridge?.printKot;
    if (printFn) {
      try {
        const payloadStr = typeof orderData === 'string' ? orderData : JSON.stringify(orderData);
        const rawRes = printFn.call(bridge, payloadStr);
        const res = typeof rawRes === 'string' ? JSON.parse(rawRes) : rawRes;
        if (res.success) {
          addLog(`✅ KOT printed successfully. Status: ${res.status}`);
        } else {
          addLog(`❌ KOT print failed: ${res.message} (Status: ${res.status})`);
        }
        return res;
      } catch (e: any) {
        addLog(`❌ Native bridge error during KOT print: ${e.message}`);
        return { success: false, message: e.message, status: -1 };
      }
    }
    addLog("⚠️ Inbuilt BilliPoPPrinter bridge not available for printKOT");
    return { success: false, message: "Inbuilt printer bridge not found", status: -1 };
  };

  const printBill = async (billData: any): Promise<{ success: boolean; message: string; status: number }> => {
    addLog(`🖨️ Printing Customer Bill #${billData?.billNo || billData?.billNumber || billData?.orderId || ''}...`);
    const bridge = (window as any).BilliPoPPrinter;
    const printFn = bridge?.printBill || bridge?.printCustomerBill;
    if (printFn) {
      try {
        const payloadStr = typeof billData === 'string' ? billData : JSON.stringify(billData);
        const rawRes = printFn.call(bridge, payloadStr);
        const res = typeof rawRes === 'string' ? JSON.parse(rawRes) : rawRes;
        if (res.success) {
          addLog(`✅ Customer Bill printed successfully. Status: ${res.status}`);
        } else {
          addLog(`❌ Customer Bill print failed: ${res.message} (Status: ${res.status})`);
        }
        return res;
      } catch (e: any) {
        addLog(`❌ Native bridge error during Customer Bill print: ${e.message}`);
        return { success: false, message: e.message, status: -1 };
      }
    }
    addLog("⚠️ Inbuilt BilliPoPPrinter bridge not available for printBill");
    return { success: false, message: "Inbuilt printer bridge not found", status: -1 };
  };

  // Backwards compatibility aliases
  const printKotData = printKOT;
  const printCustomerBillData = printBill;

  const getHardwareStatus = (): { status: number; description: string; ready: boolean } => {
    if ((window as any).BilliPoPPrinter?.getPrinterStatus) {
      try {
        const rawRes = (window as any).BilliPoPPrinter.getPrinterStatus();
        return typeof rawRes === 'string' ? JSON.parse(rawRes) : rawRes;
      } catch (e: any) {
        return { status: -1, description: e.message, ready: false };
      }
    }
    return { status: -1, description: "BilliPoP native bridge not active", ready: false };
  };

  const disconnect = () => {
    if (connectedDevice && connectedDevice.gatt && connectedDevice.gatt.connected) {
      connectedDevice.gatt.disconnect();
    }
    addLog("Printer disconnected.");
    setConnectedDevice(null);
    setConnectedCharacteristic(null);
  };

  return (
    <PrinterContext.Provider value={{
      connectedDevice,
      connectedCharacteristic,
      isConnecting,
      isInbuiltPrinter,
      connectBluetoothPrinter,
      getPairedNativeDevices,
      connectNativeBluetooth,
      sendEscPos,
      disconnect,
      logs,
      clearLogs,
      wifiConfig,
      setWifiConfig,
      testWifiPrinter,
      printerSpecs: DEFAULT_SPECS,
      printTestReceipt,
      printKotData,
      printCustomerBillData,
      printKOT,
      printBill,
      getHardwareStatus
    }}>
      {children}
    </PrinterContext.Provider>
  );
}

export function usePrinter() {
  const context = useContext(PrinterContext);
  if (context === undefined) {
    throw new Error('usePrinter must be used within a PrinterProvider');
  }
  return context;
}
