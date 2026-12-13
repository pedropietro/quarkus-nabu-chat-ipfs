import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

/** Identity and connectivity of the embedded Nabu node (GET /api/node). */
export interface NodeStatus {
  peerId: string;
  addresses: string[];
  peers: string[];
}

@Injectable({ providedIn: 'root' })
export class NodeService {
  private readonly http = inject(HttpClient);

  status(): Observable<NodeStatus> {
    return this.http.get<NodeStatus>('/api/node');
  }
}
