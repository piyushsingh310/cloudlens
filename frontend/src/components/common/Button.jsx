import styles from './Button.module.css';

function Button({ children, variant = 'primary', size = 'md', className = '', ...props }) {
  const btnClass = `${styles.button} ${styles[variant]} ${styles[size]} ${className}`;
  
  return (
    <button className={btnClass} {...props}>
      {children}
    </button>
  );
}

export default Button;
