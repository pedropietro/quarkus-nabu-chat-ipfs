import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, throwError } from 'rxjs';

/** This node, as returned by GET /api/node. */
export interface NodeView {
  peerId: string;
  nickname: string | null;
  addresses: string[];
  connectedPeers: number;
  roomPeers: string[];
}

/** A chat message, as returned by the API and pushed by the WebSocket. */
export interface MessageView {
  id: string;
  peerId: string;
  nickname: string | null;
  text: string;
  sentAt: string;
  own: boolean;
}

/** Turns an API failure into a message the user can read. */
export function errorMessage(error: unknown): string {
  if (error instanceof HttpErrorResponse) {
    if (typeof error.error?.message === 'string') {
      return error.error.message;
    }
    if (error.status === 0) {
      return 'Sem conexão com o nó local.';
    }
  }
  return 'Algo deu errado. Tente de novo.';
}

@Injectable({ providedIn: 'root' })
export class ChatApi {
  private readonly http = inject(HttpClient);

  node(): Observable<NodeView> {
    return this.http.get<NodeView>('/api/node');
  }

  send(text: string): Observable<MessageView> {
    return this.http.post<MessageView>('/api/messages', { text }).pipe(catchError(rethrow));
  }

  changeNickname(nickname: string | null): Observable<{ nickname: string | null }> {
    return this.http
      .put<{ nickname: string | null }>('/api/nickname', { nickname })
      .pipe(catchError(rethrow));
  }

  connect(multiaddr: string): Observable<{ peerId: string }> {
    return this.http
      .post<{ peerId: string }>('/api/peers', { multiaddr })
      .pipe(catchError(rethrow));
  }
}

function rethrow(error: unknown) {
  return throwError(() => new Error(errorMessage(error)));
}
