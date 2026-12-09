import { requirePrinterAcceptance, submitThermalJob, WIFI_PRINT_UNAVAILABLE } from './printTransport';

async function expectRejection(action: () => unknown, message: string) {
  try {
    await action();
  } catch (error) {
    if (error instanceof Error && error.message === message) return;
    throw error;
  }
  throw new Error('Expected the print job to be rejected.');
}

export async function verifySimulatedPrinterTransport() {
  const payload = Uint8Array.of(0x1b, 0x40, 0x1d, 0x56, 0x41, 0);
  await expectRejection(() => submitThermalJob(payload, undefined, undefined, true), WIFI_PRINT_UNAVAILABLE);

  const received: Uint8Array[] = [];
  const transport = await submitThermalJob(payload, async bytes => { received.push(bytes); }, undefined, true);
  if (transport !== 'Bluetooth' || received.length !== 1 || received[0] !== payload) {
    throw new Error('Bluetooth must accept the original job exactly once, including its cut command.');
  }

  const rejected = () => ({ success: false, message: 'Printer out of paper' });
  await expectRejection(() => submitThermalJob(payload, undefined, rejected, false), 'Printer out of paper');
  await expectRejection(() => requirePrinterAcceptance('{}'),
    'The print service did not confirm the job. Check the printer before retrying.');

  let fallbackCalls = 0;
  const fallback = () => { fallbackCalls++; return '{"success":true}'; };
  await expectRejection(() => submitThermalJob(payload, async () => { throw new Error('Link lost'); }, fallback, true), 'Link lost');
  if (fallbackCalls !== 0) throw new Error('An uncertain Bluetooth job must never be replayed to another printer.');
  if (await submitThermalJob(payload, undefined, fallback, true) !== 'built-in printer' || Number(fallbackCalls) !== 1) {
    throw new Error('An available built-in service must accept the job even when Wi-Fi is configured.');
  }
}
