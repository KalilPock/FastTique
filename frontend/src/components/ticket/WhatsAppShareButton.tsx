interface Props {
  eventTitle: string;
  shareUrl: string;
}

export default function WhatsAppShareButton({ eventTitle, shareUrl }: Props) {
  if (!shareUrl) {
    return null;
  }

  const text = `Meu ingresso para ${eventTitle}: ${shareUrl}`;

  return (
    <a
      href={`https://wa.me/?text=${encodeURIComponent(text)}`}
      target="_blank"
      rel="noreferrer"
      className="block w-full rounded-card border border-brand-600 px-4 py-3 text-center text-base font-semibold text-brand-700"
    >
      Compartilhar no WhatsApp
    </a>
  );
}
