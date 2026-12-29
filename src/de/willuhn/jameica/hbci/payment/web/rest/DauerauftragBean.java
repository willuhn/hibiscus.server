package de.willuhn.jameica.hbci.payment.web.rest;

import java.util.Arrays;
import java.util.Date;

import javax.servlet.http.HttpServletRequest;

import de.willuhn.datasource.rmi.DBIterator;
import de.willuhn.jameica.hbci.HBCI;
import de.willuhn.jameica.hbci.HBCIProperties;
import de.willuhn.jameica.hbci.Settings;
import de.willuhn.jameica.hbci.payment.Plugin;
import de.willuhn.jameica.hbci.payment.util.JsonUtil;
import de.willuhn.jameica.hbci.payment.web.beans.Welcome;
import de.willuhn.jameica.hbci.rmi.BaseDauerauftrag;
import de.willuhn.jameica.hbci.rmi.Konto;
import de.willuhn.jameica.hbci.rmi.SepaDauerauftrag;
import de.willuhn.jameica.hbci.rmi.Turnus;
import de.willuhn.jameica.hbci.server.BPDUtil;
import de.willuhn.jameica.hbci.server.BPDUtil.Query;
import de.willuhn.jameica.hbci.server.BPDUtil.Support;
import de.willuhn.jameica.hbci.server.hbci.tests.TurnusRestriction;
import de.willuhn.jameica.hbci.synchronize.SynchronizeBackend;
import de.willuhn.jameica.hbci.synchronize.SynchronizeEngine;
import de.willuhn.jameica.hbci.synchronize.jobs.SynchronizeJob;
import de.willuhn.jameica.hbci.synchronize.jobs.SynchronizeJobSepaDauerauftragStore;
import de.willuhn.jameica.hbci.util.StringUtils;
import de.willuhn.jameica.services.BeanService;
import de.willuhn.jameica.system.Application;
import de.willuhn.jameica.webadmin.annotation.Doc;
import de.willuhn.jameica.webadmin.annotation.Path;
import de.willuhn.jameica.webadmin.annotation.Request;
import de.willuhn.jameica.webadmin.rest.AutoRestBean;
import de.willuhn.util.ApplicationException;
import de.willuhn.util.I18N;
import de.willuhn.util.TypedProperties;

/**
 * REST-Bean zum Zugriff auf die SEPA-Dauerauftraege.
 */
@Doc("Hibiscus: Bietet Zugriff auf SEPA-Daueraufträge")
public class DauerauftragBean implements AutoRestBean
{
  private final static I18N i18n = Application.getPluginLoader().getPlugin(Plugin.class).getResources().getI18N();

  @Request
  private HttpServletRequest request = null;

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

  /**
   * Aendert einen Dauerauftrag bei der Bank.
   * @param id die ID des Dauerauftrages.
   * @return Die Eigenschaften des Dauerauftrages mit den neuen Werten.
   * @throws Exception
   */
  @Doc(value="Ändert den SEPA-Dauerauftrag mit der angegebenen ID bei der Bank. " +
             "Die Funktion erwartet die zu ändernden Eigenschaften als Parameter via POST. " +
             "Alle anderen werden so mitgeschickt, wie sie bei der letzten Synchronisierung waren.<br/>" +
             "<ul>" +
             "  <li><b>betrag</b>: Betrag im Format 000,00 (ohne Tausendertrennzeichen)</li>" +
             "  <li><b>name</b>: Inhaber-Name des Gegenkontos</li>" +
             "  <li><b>iban</b>: IBAN des Gegenkontos, nur zusammen mit BIC und Name</li>" +
             "  <li><b>bic</b>: BIC des Gegenkontos, nur zusammen mit der IBAN</li>" +
             "  <li><b>zweck</b>: Verwendungszweck</li>" +
             "  <li><b>zahltag</b>: Tag des Monats (1-30 oder 99 für den Monatsletzten), bei wöchentlicher Zahlung der Wochentag (1-7). Erst nach der ersten Zahlung änderbar</li>" +
             "</ul>" +
             "Die Änderung wird sofort im Hintergrund an die Bank gesendet. " +
             "Hat die Bank sie angenommen, erscheinen die neuen Werte in hibiscus/dauerauftrag/list. " +
             "Bei manchen Banken erhält der Dauerauftrag dabei eine neue ID",
       example="hibiscus/dauerauftrag/update/1234")
  @Path("/hibiscus/dauerauftrag/update/([0-9]{1,8})$")
  public Object update(String id) throws Exception
  {
    if (!"POST".equals(request.getMethod()))
      throw new ApplicationException(i18n.tr("Die Funktion muss per POST aufgerufen werden"));

    if (new Welcome().isRunning())
      throw new ApplicationException(i18n.tr("Synchronisierung läuft bereits"));

    SepaDauerauftrag d = (SepaDauerauftrag) Settings.getDBService().createObject(SepaDauerauftrag.class,id);
    Konto konto        = d.getKonto();
    Support support    = BPDUtil.getSupport(konto,Query.DauerEdit);
    // Ohne echte Order-ID kann die Bank den Auftrag nicht zuordnen
    if (!d.isActive() || BaseDauerauftrag.ORDERID_PLACEHOLDER.equals(d.getOrderID()) || support == null || !support.isSupported())
      throw new ApplicationException(i18n.tr("Der Dauerauftrag kann bei der Bank nicht geändert werden"));

    TypedProperties bpd = support.getBpd();
    String betrag  = getParameter("betrag",bpd,"valueeditable");
    String name    = getParameter("name",bpd,"recnameeditable");
    String iban    = getParameter("iban",bpd,"recktoeditable");
    String bic     = getParameter("bic",bpd,"recktoeditable");
    String zweck   = getParameter("zweck",bpd,"usageeditable");
    String zahltag = getParameter("zahltag",bpd,"execdayeditable");

    if (betrag == null && name == null && iban == null && bic == null && zweck == null && zahltag == null)
      throw new ApplicationException(i18n.tr("Keine Änderungen angegeben"));

    if (betrag != null)
    {
      // Nicht per HBCI.DECIMALFORMAT. Das haengt von der Sprache des Servers ab: Bei englischer Locale wird aus "12,34" dort 12
      if (!betrag.matches("[0-9]+([,.][0-9]{1,2})?"))
        throw new ApplicationException(i18n.tr("Betrag ungültig: {0}",betrag));

      double neu = Double.parseDouble(betrag.replace(',','.'));
      if (neu == 0d)
        throw new ApplicationException(i18n.tr("Betrag ungültig: {0}",betrag));
      if (neu > d.getBetrag() && neu > Settings.getUeberweisungLimit())
        throw new ApplicationException(i18n.tr("Auftragslimit überschritten: {0}",HBCI.DECIMALFORMAT.format(Settings.getUeberweisungLimit())));
      d.setBetrag(neu);
    }

    if (name != null)
    {
      HBCIProperties.checkLength(name,HBCIProperties.HBCI_TRANSFER_NAME_MAXLENGTH);
      HBCIProperties.checkChars(name,HBCIProperties.HBCI_SEPA_VALIDCHARS);
      d.setGegenkontoName(name);
    }

    if (iban != null || bic != null)
    {
      if (iban == null || bic == null)
        throw new ApplicationException(i18n.tr("IBAN und BIC können nur zusammen geändert werden"));
      // Sonst ginge die neue IBAN mit dem Namen des bisherigen Empfaengers an die Bank
      if (name == null && bpd.getBoolean("recnameeditable",true))
        throw new ApplicationException(i18n.tr("Zu einer neuen IBAN muss auch der Name angegeben werden"));

      HBCIProperties.checkChars(iban,HBCIProperties.HBCI_IBAN_VALIDCHARS);
      HBCIProperties.checkLength(iban,HBCIProperties.HBCI_IBAN_MAXLENGTH);
      HBCIProperties.checkIBAN(iban);
      d.setGegenkontoNummer(iban);
      d.setGegenkontoBLZ(HBCIProperties.checkBIC(bic));
    }

    if (zweck != null)
    {
      HBCIProperties.checkLength(zweck,HBCIProperties.HBCI_SEPATRANSFER_USAGE_MAXLENGTH);
      HBCIProperties.checkChars(zweck,HBCIProperties.HBCI_SEPA_VALIDCHARS);
      d.setZweck(zweck);
    }

    if (zahltag != null)
    {
      // Das Datum der ersten Zahlung wuerde sonst nicht mehr zum Zahltag passen
      if (d.getErsteZahlung() == null || d.getErsteZahlung().after(new Date()))
        throw new ApplicationException(i18n.tr("Der Zahltag kann erst nach der ersten Zahlung geändert werden"));

      Turnus turnus = d.getTurnus();
      if (!zahltag.matches(turnus.getZeiteinheit() == Turnus.ZEITEINHEIT_MONATLICH ? "[1-9]|[12][0-9]|30|99" : "[1-7]"))
        throw new ApplicationException(i18n.tr("Zahltag ungültig: {0}",zahltag));
      turnus.setTag(Integer.parseInt(zahltag));
      new TurnusRestriction(turnus,bpd).test();
      d.setTurnus(turnus);
    }

    // Wir speichern hier noch nicht. Das macht der Job, wenn die Bank die Aenderung angenommen hat
    Class<SynchronizeJobSepaDauerauftragStore> type = SynchronizeJobSepaDauerauftragStore.class;
    BeanService bs             = Application.getBootLoader().getBootable(BeanService.class);
    SynchronizeBackend backend = bs.get(SynchronizeEngine.class).getBackend(type,konto);
    SynchronizeJob job         = backend.create(type,konto);
    job.setContext(SynchronizeJob.CTX_ENTITY,d);

    Object result = JsonUtil.toJson(d);
    backend.execute(Arrays.asList(job));
    return result;
  }

  /**
   * Liefert den Wert des Parameters.
   * @param name Name des Parameters.
   * @param bpd die BPD der Bank.
   * @param permission Name des BPD-Parameters, der angibt, ob die Eigenschaft geaendert werden darf.
   * @return der Wert oder NULL, wenn er nicht angegeben ist.
   * @throws ApplicationException wenn der Wert leer ist oder die Bank die Aenderung nicht erlaubt.
   */
  private String getParameter(String name, TypedProperties bpd, String permission) throws ApplicationException
  {
    String value = request.getParameter(name);
    if (value == null)
      return null;
    if (StringUtils.isBlank(value))
      throw new ApplicationException(i18n.tr("Kein Wert angegeben: {0}",name));
    if (!bpd.getBoolean(permission,true))
      throw new ApplicationException(i18n.tr("Die Bank erlaubt das Ändern dieser Eigenschaft nicht: {0}",name));
    return value.trim();
  }
}
