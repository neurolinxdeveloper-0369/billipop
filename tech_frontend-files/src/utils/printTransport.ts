export const WIFI_PRINT_UNAVAILABLE = 'Direct Wi-Fi printing is unavailable on this device. Use a connected Bluetooth or built-in printer, or select an installed printer in the system print dialog where available.';
export const RECEIPT_COPY_LABEL = 'RECEIPT COPY';

export function requirePrinterAcceptance(response: unknown): void {
  const reply = typeof response === 'string' ? JSON.parse(response) : response;
  if (reply === true || reply?.success === true) return;
  throw new Error(typeof reply?.message === 'string' && reply.message
    ? reply.message
    : 'The print service did not confirm the job. Check the printer before retrying.');
}

export async function submitThermalJob(
  payload: Uint8Array,
  bluetooth: ((bytes: Uint8Array) => Promise<void>) | undefined,
  builtIn: ((bytes: Uint8Array) => unknown) | undefined,
  wifiEnabled: boolean,
): Promise<'Bluetooth' | 'built-in printer'> {
  if (bluetooth) {
    await bluetooth(payload);
    return 'Bluetooth';
  }
  if (builtIn) {
    requirePrinterAcceptance(await builtIn(payload));
    return 'built-in printer';
  }
  throw new Error(wifiEnabled ? WIFI_PRINT_UNAVAILABLE : 'No supported thermal printer is connected.');
}
