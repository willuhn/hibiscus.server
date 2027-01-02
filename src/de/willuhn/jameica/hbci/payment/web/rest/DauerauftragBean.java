package de.willuhn.jameica.hbci.payment.web.rest;

import de.willuhn.datasource.rmi.DBIterator;
import de.willuhn.jameica.hbci.Settings;
import de.willuhn.jameica.hbci.payment.util.JsonUtil;
import de.willuhn.jameica.hbci.rmi.Konto;
import de.willuhn.jameica.hbci.rmi.SepaDauerauftrag;
import de.willuhn.jameica.webadmin.annotation.Doc;
import de.willuhn.jameica.webadmin.annotation.Path;
import de.willuhn.jameica.webadmin.rest.AutoRestBean;

/**
 * REST-Bean zum Zugriff auf die SEPA-Dauerauftraege.
 */
@Doc("Hibiscus: Liefert Informationen über die SEPA-Daueraufträge")
public class DauerauftragBean implements AutoRestBean
{
  /**
   * Liefert die Dauerauftraege aller Konten.
   * @return Liste der Dauerauftraege im JSON-Format.
   * @throws Exception
   */
  @Doc(value="Liefert eine Liste der SEPA-Daueraufträge aller Konten im JSON-Format. " +
             "Geliefert wird der Stand der letzten Synchronisierung",
       example="hibiscus/dauerauftrag/list")
  @Path("/hibiscus/dauerauftrag/list$")
  public Object list() throws Exception
  {
    DBIterator i = Settings.getDBService().createList(SepaDauerauftrag.class);
    i.setOrder("ORDER BY konto_id, id");
    return JsonUtil.toJson(i);
  }

  /**
   * Liefert die Dauerauftraege eines Kontos.
   * @param kontoId ID des Kontos.
   * @return Liste der Dauerauftraege im JSON-Format.
   * @throws Exception
   */
  @Doc(value="Liefert eine Liste der SEPA-Daueraufträge für das mit der ID angegebene Konto im JSON-Format. " +
             "Geliefert wird der Stand der letzten Synchronisierung",
       example="hibiscus/dauerauftrag/list/2")
  @Path("/hibiscus/dauerauftrag/list/([0-9]{1,8})$")
  public Object list(String kontoId) throws Exception
  {
    Konto k = (Konto) Settings.getDBService().createObject(Konto.class,kontoId);
    return JsonUtil.toJson(k.getSepaDauerauftraege());
  }
}
