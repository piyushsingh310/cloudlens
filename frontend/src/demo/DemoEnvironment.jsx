import { DemoProvider, useDemo } from './DemoContext';
import DemoRoleSwitcher from './DemoRoleSwitcher';
import DemoPartnerView from './views/DemoPartnerView';
import DemoCustomerView from './views/DemoCustomerView';
import styles from './DemoEnvironment.module.css';

function DemoRouter() {
  const { currentRole } = useDemo();

  return (
    <div className={styles.wrapper}>
      {/* Visual indicator that this is a demo environment */}
      <div className={styles.demoBanner}>
        Interactive Demo Environment
      </div>
      
      <div className="container">
        {currentRole === 'PARTNER' && <DemoPartnerView />}
        {currentRole === 'CUSTOMER' && <DemoCustomerView />}
      </div>
      
      <DemoRoleSwitcher />
    </div>
  );
}

// Wrap the route component with the isolated DemoProvider
function DemoEnvironment() {
  return (
    <DemoProvider>
      <DemoRouter />
    </DemoProvider>
  );
}

export default DemoEnvironment;
