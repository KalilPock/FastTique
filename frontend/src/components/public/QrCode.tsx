import { useMemo } from 'react';
import qrcode from 'qrcode-generator';

interface Props {
  value: string;
  size?: number;
  alt?: string;
  className?: string;
}

export default function QrCode({ value, size = 240, alt = 'QR Code', className }: Props) {
  const dataUrl = useMemo(() => {
    if (!value) {
      return '';
    }
    const qr = qrcode(0, 'M');
    qr.addData(value);
    qr.make();
    return qr.createDataURL(6, 2);
  }, [value]);

  if (!dataUrl) {
    return null;
  }

  return (
    <img
      src={dataUrl}
      width={size}
      height={size}
      alt={alt}
      className={className ?? 'mx-auto rounded-card bg-white'}
    />
  );
}
