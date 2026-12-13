import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of } from 'rxjs';
import { NodeService, NodeStatus } from './node/node.service';

type NodeView = { state: 'loading' } | { state: 'ready'; node: NodeStatus } | { state: 'error' };

@Component({
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  private readonly nodes = inject(NodeService);

  protected readonly view = toSignal(
    this.nodes.status().pipe(
      map((node): NodeView => ({ state: 'ready', node })),
      catchError(() => of<NodeView>({ state: 'error' })),
    ),
    { initialValue: { state: 'loading' } as NodeView },
  );
}
