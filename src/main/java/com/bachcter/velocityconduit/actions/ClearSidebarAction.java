package com.bachcter.velocityconduit.actions;

/** M43f: {@code clear_sidebar}: takes the sidebar away; the one of the server behind comes back. */
public final class ClearSidebarAction implements VisibleAction {
   @Override
   public void run(ExecutionContext context) {
      if (context.receiver() != null) {
         LiveScreens.all().clearSidebar(context.receiver());
      }
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}
