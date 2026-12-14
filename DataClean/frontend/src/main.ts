import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { requestedWithInterceptor } from './requested-with.interceptor';
import { bootstrapApplication } from '@angular/platform-browser';
import { Dashboard } from './dashboard';

bootstrapApplication(Dashboard, { providers: [provideHttpClient(withInterceptors([requestedWithInterceptor]))] }).catch(console.error);
