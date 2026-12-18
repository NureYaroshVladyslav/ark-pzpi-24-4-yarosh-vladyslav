type AuthFields = {
  registering: boolean;
  name: string;
  email: string;
  password: string;
  confirmation: string;
  emailTypeMismatch: boolean;
};

type ValidationIssue = {
  field: 'name' | 'email' | 'password' | 'confirmation';
  message: string;
};

export function validateAuthFields({registering,name,email,password,confirmation,emailTypeMismatch}:AuthFields):ValidationIssue|null {
  if(registering && !name.trim()) return {field:'name',message:'Введіть ім’я.'};
  if(registering && name.length>120) return {field:'name',message:'Ім’я має містити не більше 120 символів.'};
  if(!email.trim()) return {field:'email',message:'Введіть електронну пошту.'};
  if(emailTypeMismatch) return {field:'email',message:'Введіть коректну адресу електронної пошти.'};
  if(!password) return {field:'password',message:'Введіть пароль.'};
  if(registering && password.length<8) return {field:'password',message:'Пароль має містити щонайменше 8 символів.'};
  if(password.length>128) return {field:'password',message:'Пароль має містити не більше 128 символів.'};
  if(registering && !confirmation) return {field:'confirmation',message:'Повторіть пароль.'};
  if(registering && password!==confirmation) return {field:'confirmation',message:'Паролі не збігаються.'};
  return null;
}
