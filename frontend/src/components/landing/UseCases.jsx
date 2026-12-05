import { Store, Utensils, Home, Users } from 'lucide-react';
import styles from './UseCases.module.css';

function UseCases() {
  const cases = [
    {
      title: "Marketplaces",
      tags: ["High Volume", "User Uploads"],
      description: "Allow your sellers to upload product photos without worrying about server bandwidth or storage limits.",
      icon: <Store className={styles.cardIcon} size={24} />
    },
    {
      title: "Food Delivery",
      tags: ["Quality Preserved", "Fast Delivery"],
      description: "Deliver appetizing menu photos fast, automatically compressed for mobile devices.",
      icon: <Utensils className={styles.cardIcon} size={24} />
    },
    {
      title: "Property Platforms",
      tags: ["Bulk Uploads", "Safety Scanning"],
      description: "Manage thousands of listing photos safely, automatically screening out inappropriate content.",
      icon: <Home className={styles.cardIcon} size={24} />
    },
    {
      title: "Social Communities",
      tags: ["Content Safety", "Avatars"],
      description: "Keep your community safe with automated moderation and optimized profile assets.",
      icon: <Users className={styles.cardIcon} size={24} />
    }
  ];

  return (
    <section className={`section ${styles.section}`}>
      <div className="container">
        <div className={styles.header}>
          <h2 className={styles.title}>Built for scale</h2>
          <p className={styles.subtitle}>Designed for applications that handle large volumes of media.</p>
        </div>

        <div className={styles.bentoGrid}>
          {cases.map((uc, idx) => (
            <div key={idx} className={`${styles.card} ${styles['card' + idx]}`}>
              <div className={styles.cardHeader}>
                <div className={styles.iconWrapper}>{uc.icon}</div>
                <div className={styles.tags}>
                  {uc.tags.map((tag, i) => (
                    <span key={i} className={styles.tag}>{tag}</span>
                  ))}
                </div>
              </div>
              <h3 className={styles.cardTitle}>{uc.title}</h3>
              <p className={styles.cardDesc}>{uc.description}</p>
            </div>
          ))}
        </div>
      </div>
    </section>
  );
}

export default UseCases;
