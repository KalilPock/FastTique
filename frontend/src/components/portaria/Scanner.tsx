import { useEffect, useRef, useState } from 'react';
import { createScanGate } from '../../lib/offline/scanGate';

interface Props {
  onScan: (value: string) => void;
  disabled?: boolean;
}

export default function Scanner({ onScan, disabled }: Props) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const onScanRef = useRef(onScan);
  const gateRef = useRef(createScanGate());
  const [error, setError] = useState<string | null>(null);
  const [manual, setManual] = useState('');

  onScanRef.current = onScan;

  useEffect(() => {
    if (disabled || !videoRef.current) {
      return;
    }

    let scanner: any = null;
    let active = true;

    (async () => {
      try {
        const module = await import('qr-scanner');
        const QrScanner = module.default;
        if (!active || !videoRef.current) {
          return;
        }
        scanner = new QrScanner(
          videoRef.current,
          (result: unknown) => {
            const value =
              typeof result === 'string'
                ? result
                : (result as { data?: string })?.data ?? '';
            if (value && gateRef.current.accept(value)) {
              onScanRef.current(value);
            }
          },
          { preferredCamera: 'environment' },
        );
        await scanner.start();
      } catch (cause) {
        setError('Câmera indisponível. Use a digitação manual.');
      }
    })();

    return () => {
      active = false;
      scanner?.destroy();
    };
  }, [disabled]);

  function submitManual(event: React.FormEvent) {
    event.preventDefault();
    const value = manual.trim();
    if (value && gateRef.current.accept(value)) {
      onScanRef.current(value);
      setManual('');
    }
  }

  return (
    <div className="space-y-3">
      <div className="overflow-hidden rounded-card border border-slate-200 bg-black">
        <video ref={videoRef} className="aspect-square w-full object-cover" playsInline muted />
      </div>
      {error && <p className="text-sm text-red-700">{error}</p>}
      <form onSubmit={submitManual} className="flex gap-2">
        <input
          value={manual}
          onChange={(event) => setManual(event.target.value)}
          placeholder="Digitar código/QR manualmente"
          className="flex-1 rounded-card border border-slate-300 px-3 py-2 text-sm"
        />
        <button
          type="submit"
          className="rounded-card bg-brand-600 px-4 py-2 text-sm font-semibold text-white"
        >
          Ler
        </button>
      </form>
    </div>
  );
}
