// Shared business details used across the site. Edit here, and every page updates.
export const contacts = [
  { name: 'Karthik', phone: '+91 96321 89321' },
  { name: 'Shravan', phone: '+91 63615 24288' },
];

export const tel = (phone) => `tel:${phone.replace(/\s/g, '')}`;
export const whatsapp = (phone, text = 'Hi SURFIRA, I would like to book a surf lesson.') =>
  `https://wa.me/${phone.replace(/\D/g, '')}?text=${encodeURIComponent(text)}`;

export const tagline = 'Ride the current. Find your balance.';
