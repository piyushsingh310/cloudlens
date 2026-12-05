// This file contains STATIC DEMO DATA for the recruiter environment ONLY.
// It is deliberately isolated and must not be used in the real application.

export const demoPartners = [
  { id: 'p1', name: 'Zomato Food Deliveries', type: 'Food Delivery' },
  { id: 'p2', name: 'Airbnb Rentals', type: 'Property Platform' }
];

export const demoMedia = [
  {
    id: 'm1',
    originalName: 'burger_high_res_v2.png',
    url: 'https://images.unsplash.com/photo-1568901346375-23c9450c58cd?auto=format&fit=crop&w=400&q=80',
    status: 'COMPLETED',
    safetyState: 'SAFE',
    partnerId: 'p1',
    originalSize: '5.2 MB',
    optimizedSize: '1.1 MB'
  },
  {
    id: 'm2',
    originalName: 'pizza_campaign_final.jpg',
    url: 'https://images.unsplash.com/photo-1513104890138-7c749659a591?auto=format&fit=crop&w=400&q=80',
    status: 'COMPLETED',
    safetyState: 'SAFE',
    partnerId: 'p1',
    originalSize: '4.8 MB',
    optimizedSize: '950 KB'
  },
  {
    id: 'm3',
    originalName: 'menu_scanned_upload.jpg',
    url: 'https://images.unsplash.com/photo-1555396273-367ea4eb4db5?auto=format&fit=crop&w=400&q=80',
    status: 'PROCESSING',
    safetyState: 'REVIEW',
    partnerId: 'p1',
    originalSize: '2.1 MB',
    optimizedSize: null
  },
  {
    id: 'm4',
    originalName: 'inappropriate_user_upload.jpg',
    url: 'https://images.unsplash.com/photo-1582213782179-e0d53f98f2ca?auto=format&fit=crop&w=400&q=80', // Will be blurred
    status: 'COMPLETED',
    safetyState: 'FLAGGED',
    partnerId: 'p1',
    originalSize: '3.4 MB',
    optimizedSize: '1.2 MB'
  },
  {
    id: 'm5',
    originalName: 'villa_exterior_raw.cr2',
    url: 'https://images.unsplash.com/photo-1600596542815-ffad4c1539a9?auto=format&fit=crop&w=400&q=80',
    status: 'COMPLETED',
    safetyState: 'SAFE',
    partnerId: 'p2',
    originalSize: '24.5 MB',
    optimizedSize: '2.3 MB'
  },
  {
    id: 'm6',
    originalName: 'living_room_staging.png',
    url: 'https://images.unsplash.com/photo-1600210492486-724fe5c67fb0?auto=format&fit=crop&w=400&q=80',
    status: 'PENDING',
    safetyState: 'SAFE',
    partnerId: 'p2',
    originalSize: '6.7 MB',
    optimizedSize: null
  }
];


